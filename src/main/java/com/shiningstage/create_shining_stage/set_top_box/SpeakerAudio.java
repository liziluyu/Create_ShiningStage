package com.shiningstage.create_shining_stage.set_top_box;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

/** Client-thread spatial audio. Source leases do not depend on rendering a monitor. */
final class SpeakerAudio {
    private static final Map<UUID, List<SpeakerRoutes.Speaker>> ROUTES = new HashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static double radius;
    private static long received;

    static void routes(SpeakerRoutes.Routes packet) {
        var previous = Set.copyOf(ROUTES.keySet());
        ROUTES.clear();
        for (var speaker : packet.speakers())
            ROUTES.computeIfAbsent(speaker.source(), k -> new ArrayList<>()).add(speaker);
        radius = packet.radius();
        received = VideoState.localTime();
        if (!previous.equals(ROUTES.keySet())) VideoClient.refreshWatches();
    }

    static Set<UUID> sources() { return ROUTES.keySet(); }

    static void tick(Minecraft mc, long now) {
        if (now - received > 10000) ROUTES.clear();
        SESSIONS.entrySet().removeIf(entry -> {
            if (ROUTES.containsKey(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
        Vec3 listener = mc.gameRenderer.getMainCamera().getPosition();
        for (var entry : ROUTES.entrySet()) {
            UUID id = entry.getKey();
            var state = VideoClient.state(id);
            long position = state == null ? 0 : VideoClient.position(state);
            var clusters = new ArrayList<Cluster>();
            if (VideoClient.playable(id) && state != null && state.playing() && position < state.durationMs()
                    && mc.options.getSoundSourceVolume(SoundSource.BLOCKS) > 0
                    && mc.options.getSoundSourceVolume(SoundSource.MASTER) > 0) {
                for (var speaker : entry.getValue()) {
                    Vec3 point = speaker.position(mc.level);
                    if (point == null || point.distanceToSqr(listener) >= SpeakerRoutes.RANGE * SpeakerRoutes.RANGE) continue;
                    Cluster nearest = null;
                    double best = radius * radius;
                    for (var group : clusters) {
                        double d = group.center.distanceToSqr(point);
                        if (d <= best) { nearest = group; best = d; }
                    }
                    if (nearest == null) clusters.add(new Cluster(point));
                    else nearest.add(point);
                }
            }
            if (clusters.isEmpty()) {
                var old = SESSIONS.remove(id);
                if (old != null) old.close();
                continue;
            }
            SESSIONS.computeIfAbsent(id, k -> new Session()).update(mc, state, position, mix(listener, clusters), now);
        }
    }

    static void stopStreams() {
        SESSIONS.values().forEach(Session::close);
        SESSIONS.clear();
    }

    static void clearRoutes() {
        ROUTES.clear();
    }

    private static final class Cluster {
        Vec3 center;
        int members = 1;
        Cluster(Vec3 point) { center = point; }
        void add(Vec3 point) { center = center.lerp(point, 1.0 / ++members); }
    }

    private record Placement(Vec3 point, float gain) {}

    // Two independent OpenAL streams of the same recording start on different
    // samples. Combine directions, not copies of the waveform, to avoid comb filtering.
    private static Placement mix(Vec3 listener, List<Cluster> groups) {
        if (groups.size() == 1) return new Placement(groups.get(0).center, 1);
        double range = SpeakerRoutes.RANGE, closest = range, total = 0;
        Vec3 offset = Vec3.ZERO;
        for (Cluster group : groups) {
            Vec3 delta = group.center.subtract(listener);
            double distance = delta.length();
            double strength = (range - distance) / (1 + distance);
            double weight = strength * strength;
            offset = offset.add(delta.scale(weight));
            total += weight;
            closest = Math.min(closest, distance);
        }
        offset = offset.scale(1.0 / total);
        // Keep linear attenuation equal to the strongest cluster. Speakers on
        // opposite sides can center the sound, but must not make it louder.
        double length = offset.length();
        if (length > closest) offset = offset.scale(closest / length);
        float gain = (float) ((range - closest) / (range - Math.min(closest, length)));
        return new Placement(listener.add(offset), gain);
    }

    private static final class Session {
        private Voice voice;
        private AudioFeed feed;
        private String url;
        private long revision = -1, last, retryAt;
        private boolean loop;
        private boolean warned;

        void update(Minecraft mc, VideoState state, long position, Placement placement, long now) {
            boolean changed = !state.url().equals(url) || (state.revision() != revision
                && (state.loop() == loop || Math.abs(position - last) > 150));
            if (changed || position + 100 < last || position > last + 1500) {
                close();
                url = state.url();
                if (changed) { retryAt = 0; warned = false; }
            }
            revision = state.revision();
            loop = state.loop();
            last = position;
            if (now < retryAt) return;
            if (feed == null) feed = new AudioFeed(url, position);
            feed.sync(position);
            if (feed.failed) {
                close();
                retryAt = now + 30000;
                if (!warned && mc.player != null) {
                    warned = true;
                    mc.player.displayClientMessage(Component.translatable("gui.create_shining_stage.video.audio_failed"), true);
                }
                return;
            }
            if (!feed.ready) return;
            SoundManager manager = mc.getSoundManager();
            if (voice != null && now >= voice.checkAt && !manager.isActive(voice)) {
                voice.finish(manager);
                voice = null;
            }
            if (voice == null) {
                voice = new Voice(feed, now);
                voice.move(placement);
                manager.play(voice);
            } else voice.move(placement);
        }

        void close() {
            if (feed != null) feed.close();
            feed = null;
            if (voice != null) voice.finish(Minecraft.getInstance().getSoundManager());
            voice = null;
        }
    }

    /** Supply PCM through the engine's streaming hook, retaining its normal device,
     * attenuation, pause handling and block-volume controls without an OGG placeholder. */
    private static final class Voice extends AbstractTickableSoundInstance {
        private static final ResourceLocation ID = new ResourceLocation(CreateShiningStage.MOD_ID, "speaker_audio");
        private static final Sound STREAM = new Sound(ID.toString(), ConstantFloat.of(1), ConstantFloat.of(1),
            1, Sound.Type.FILE, true, false, SpeakerRoutes.RANGE);
        private final AudioFeed feed;
        final long checkAt;

        Voice(AudioFeed feed, long now) {
            super(SoundEvent.createVariableRangeEvent(ID), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.feed = feed;
            checkAt = now + 1500;
        }

        void move(Placement placement) {
            x = placement.point.x;
            y = placement.point.y;
            z = placement.point.z;
            volume = placement.gain;
        }

        void finish(SoundManager manager) {
            stop();
            manager.stop(this);
        }

        @Override public void tick() {}
        @Override public WeighedSoundEvents resolve(SoundManager manager) {
            sound = STREAM;
            var event = new WeighedSoundEvents(ID, null);
            event.addSound(sound);
            return event;
        }

        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library, Sound sound, boolean loop) {
            return CompletableFuture.completedFuture(feed.stream());
        }
    }
}
