package com.shiningstage.create_shining_stage.set_top_box;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.monitor.MonitorBlockEntity;
import com.shiningstage.create_shining_stage.monitor.MonitorResolution;
import com.shiningstage.create_shining_stage.monitor.MonitorResolution.AllocationSize;
import com.shiningstage.create_shining_stage.monitor.MonitorResolution.Target;
import com.shiningstage.create_shining_stage.monitor.MonitorWall;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Render-thread only. Decoder workers exchange frames through a single-slot mailbox. */
public final class VideoClient {
    private VideoClient() {}
    private record Key(UUID id, int width, int height) implements Target {}
    private record View(UUID monitor, double distance) {}
    private record Entry(VideoState state, long received) {}
    private static VideoPolicy policy;
    private static boolean canControl;
    private static boolean warningPending;
    private static final Map<UUID, Entry> STATES = new HashMap<>();
    private static final Map<UUID, View> VISIBLE = new HashMap<>();
    private static final Set<Key> REQUESTS = new HashSet<>();
    private static final Map<UUID, UUID> WATCHING = new LinkedHashMap<>();
    private static final Map<Key, VideoSurface> SURFACES = new HashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Set<UUID> NOTIFIED = new HashSet<>();
    private static long clockOffset;
    private static long lastWatch;
    private static boolean calibrated;

    static void configure(VideoNetwork.Settings settings) {
        warningPending = settings.policy().level() == 0 && (warningPending || settings.warn());
        if (settings.policy().equals(policy)) return;
        policy = settings.policy();
        canControl = false;
        // Do not let an old lease or a cached revision keep a newly restricted source playing.
        if (Minecraft.getInstance().screen instanceof SetTopBoxScreen box) box.policyChanged();
        clearPlayback();
    }

    static boolean canControl() {
        return policy != null && canControl;
    }

    static boolean allows(String url) {
        return policy != null && policy.allows(url);
    }

    static CompletableFuture<Long> probe(String url) {
        CompletableFuture<Long> result = new CompletableFuture<>();
        Thread thread = new Thread(() -> {
            try { result.complete(VideoDecoder.probe(url)); }
            catch (Exception | LinkageError failure) { result.completeExceptionally(failure); }
        }, "Stage media probe");
        thread.setDaemon(true);
        thread.start();
        result.whenComplete((value, error) -> { if (result.isCancelled()) thread.interrupt(); });
        return result;
    }

    @Nullable static VideoState state(UUID id) {
        Entry entry = STATES.get(id);
        return entry == null ? null : entry.state;
    }
    static long position(VideoState state) {
        return state.position(VideoState.localTime() + clockOffset);
    }

    static void receive(VideoNetwork.Snapshot packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = VideoState.localTime();
        long roundTrip = now - packet.sent();
        if (!calibrated || (packet.sent() != 0 && roundTrip >= 0 && roundTrip < 2000)) {
            clockOffset = packet.now() - now + (packet.sent() == 0 ? 0 : roundTrip / 2);
            calibrated = true;
        }
        canControl = packet.canControl();
        VideoState next = packet.state() == null ? state(packet.id()) : packet.state();
        if (next == null) return;
        if (packet.state() != null && next.durationMs() > 0 && !allows(next.url()))
            next = VideoState.empty(next.revision());
        VideoState old = state(packet.id());
        if (old == null || !old.url().equals(next.url())) NOTIFIED.remove(packet.id());
        STATES.put(packet.id(), new Entry(next, now));
        if (packet.open() != null)
            mc.setScreen(new SetTopBoxScreen(packet.open(), packet.id(), packet.box()));
    }

    static void control(BlockPos pos, UUID id, long revision, VideoNetwork.Action action, String url, long value) {
        VideoNetwork.sendToServer(new VideoNetwork.Control(pos, id, revision, action, url, value));
    }

    @Nullable public static RenderType request(MonitorBlockEntity monitor, MonitorWall.Wall wall,
                                               @Nullable UUID id, double distance, boolean main) {
        if (id == null || monitor.getMonitorId() == null
            || distance > CameraViewing.MONITOR_RANGE * CameraViewing.MONITOR_RANGE) return null;
        Key key = new Key(id, MonitorResolution.pixelSize(wall.width(), wall.height()),
            MonitorResolution.pixelSize(wall.height(), wall.width()));
        if (main) {
            REQUESTS.add(key);
            View previous = VISIBLE.get(id);
            if (previous == null || distance < previous.distance) VISIBLE.put(id, new View(monitor.getMonitorId(), distance));
        }
        VideoSurface surface = SURFACES.get(key);
        return surface == null || !surface.ready ? null : surface.type;
    }

    /** Keep ticking previously visible sources until their subscriptions and decoded frames are released. */
    public static boolean hasRenderWork() {
        return !REQUESTS.isEmpty() || !WATCHING.isEmpty() || !SURFACES.isEmpty() || !SESSIONS.isEmpty();
    }

    public static List<Target> select() {
        Set<UUID> previous = Set.copyOf(WATCHING.keySet());
        WATCHING.clear();
        VISIBLE.entrySet().stream().sorted(Comparator
            .comparing((Map.Entry<UUID, View> e) -> !playable(e.getKey()))
            .thenComparingDouble(e -> e.getValue().distance)
            .thenComparing(Map.Entry::getKey))
            .limit(2).forEach(e -> WATCHING.put(e.getKey(), e.getValue().monitor));
        if (!previous.equals(WATCHING.keySet())) lastWatch = 0;
        List<Target> selected = new ArrayList<>();
        for (Key key : REQUESTS) {
            if (WATCHING.containsKey(key.id) && playable(key.id)) selected.add(key);
        }
        REQUESTS.clear();
        VISIBLE.clear();
        return selected;
    }

    static boolean playable(UUID id) {
        Entry entry = STATES.get(id);
        return entry != null && VideoState.localTime() - entry.received < 6000 && entry.state.durationMs() > 0;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (warningPending && mc.screen == null) {
            warningPending = false;
            mc.getToasts().addToast(SystemToast.multiline(mc, SystemToast.SystemToastIds.PERIODIC_NOTIFICATION,
                Component.translatable("gui.create_shining_stage.video.unrestricted_title"),
                Component.translatable("gui.create_shining_stage.video.unrestricted")));
        }
        long now = VideoState.localTime();
        SpeakerAudio.tick(mc, now);
        if (lastWatch != 0 && now - lastWatch < 2000) return;
        lastWatch = now;
        SetTopBoxScreen screen = mc.screen instanceof SetTopBoxScreen box ? box : null;
        STATES.entrySet().removeIf(e -> now - e.getValue().received > 15000
            && (screen == null || !screen.id.equals(e.getKey())));
        if (screen != null && !WATCHING.containsKey(screen.id)) {
            VideoState current = state(screen.id);
            VideoNetwork.sendToServer(new VideoNetwork.Watch(screen.id, current == null ? -1 : current.revision(),
                now, true));
        }
        WATCHING.forEach((id, monitor) -> {
            VideoState current = state(id);
            VideoNetwork.sendToServer(new VideoNetwork.Watch(monitor, current == null ? -1 : current.revision(), now, false));
        });
        for (UUID id : SpeakerAudio.sources()) {
            if (WATCHING.containsKey(id) || (screen != null && screen.id.equals(id))) continue;
            VideoState current = state(id);
            VideoNetwork.sendToServer(new VideoNetwork.Watch(id, current == null ? -1 : current.revision(), now, true));
        }
    }

    static void refreshWatches() { lastWatch = 0; }

    public static void render(Map<Target, AllocationSize> allocations) {
        SURFACES.entrySet().removeIf(entry -> {
            if (entry.getValue().size.equals(allocations.get(entry.getKey()))) return false;
            entry.getValue().close();
            return true;
        });
        Map<UUID, AllocationSize> sizes = new HashMap<>();
        allocations.forEach((target, size) -> {
            if (target instanceof Key key)
                sizes.merge(key.id, size, (a, b) -> (long) a.width() * a.height() >= (long) b.width() * b.height() ? a : b);
        });
        long now = VideoState.localTime();
        SESSIONS.entrySet().removeIf(e -> {
            if (sizes.containsKey(e.getKey())) return false;
            if (now - e.getValue().seen < 3000 && sizes.isEmpty()) return false;
            e.getValue().close();
            return true;
        });
        for (var entry : sizes.entrySet()) {
            UUID id = entry.getKey();
            try {
                Session session = SESSIONS.computeIfAbsent(id, ignored -> new Session());
                session.update(id, entry.getValue(), now);
                if (session.frame == null) continue;
                for (var allocation : allocations.entrySet()) {
                    if (allocation.getKey() instanceof Key key && key.id.equals(id)) {
                        VideoSurface surface = SURFACES.computeIfAbsent(key, ignored -> new VideoSurface(allocation.getValue()));
                        if (session.changed || !surface.ready) surface.upload(session.frame);
                    }
                }
            } catch (RuntimeException failure) {
                Session session = SESSIONS.remove(id);
                if (session != null) session.close();
                notifyFailure(id);
            }
        }
    }

    private static void notifyFailure(UUID id) {
        var player = Minecraft.getInstance().player;
        if (player != null && NOTIFIED.add(id))
            player.displayClientMessage(Component.translatable("gui.create_shining_stage.video.failed"), true);
    }

    private static final class Session {
        VideoDecoder decoder;
        VideoDecoder.Frame frame;
        long seen;
        long retry;
        long revision;
        boolean changed;

        void update(UUID id, AllocationSize size, long now) {
            seen = now;
            changed = false;
            VideoState state = state(id);
            long pos = position(state);
            if (decoder != null && decoder.failed && retry == 0) {
                retry = now + 15000;
                notifyFailure(id);
            }
            boolean sameMedia = decoder != null && decoder.state.url().equals(state.url())
                && decoder.state.durationMs() == state.durationMs();
            // Toggling repeat changes the timeline but does not require a second HTTP seek.
            if (!sameMedia || decoder.state.playing() != state.playing() || !decoder.size.equals(size)
                || (!decoder.state.playing() && pos != decoder.position)
                || (state.revision() != revision && Math.abs(pos - decoder.position) > 100)
                || (retry != 0 && now >= retry) || pos + 150 < decoder.position
                || pos > decoder.position + 1500) {
                if (decoder != null && !sameMedia) {
                    frame = null;
                    SURFACES.forEach((key, surface) -> { if (key.id.equals(id)) surface.ready = false; });
                }
                if (decoder != null) decoder.close();
                decoder = new VideoDecoder(state, size, pos);
                retry = 0;
            }
            revision = state.revision();
            decoder.position = pos;
            VideoDecoder.Frame incoming = decoder.poll();
            if (incoming != null) {
                decoder.recycle(frame);
                frame = incoming;
                changed = true;
            }
        }
        void close() { if (decoder != null) decoder.close(); }
    }

    private static void clearPlayback() {
        SpeakerAudio.stopStreams();
        SESSIONS.values().forEach(Session::close);
        SESSIONS.clear();
        SURFACES.values().forEach(surface -> surface.close());
        SURFACES.clear();
        STATES.clear();
        NOTIFIED.clear();
        lastWatch = 0;
    }

    public static void reset() {
        clearPlayback();
        SpeakerAudio.clearRoutes();
        REQUESTS.clear();
        VISIBLE.clear();
        WATCHING.clear();
        calibrated = false;
    }

    public static void disconnect() {
        policy = null;
        canControl = false;
        warningPending = false;
        reset();
        BilibiliVideo.disconnect();
    }
}
