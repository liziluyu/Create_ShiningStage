package com.shiningstage.create_shining_stage.set_top_box;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.compat.sable.SableCompat;
import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.speaker.SpeakerBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/** Only the controller probes a URL. The server never opens media connections. */
public final class VideoNetwork {
    private VideoNetwork() {}
    enum Action { LOAD, PAUSE, PLAY, RESTART, SEEK, LOOP }
    private static final Map<ServerPlayer, Viewer> VIEWERS = new WeakHashMap<>();

    private static final class Viewer {
        final Map<UUID, Long> expires = new HashMap<>();
        long lastTick = -1;
        int packets;
        boolean allow(long tick) {
            if (lastTick != tick) { packets = 0; lastTick = tick; }
            return ++packets <= 6; // Two screen and two audio leases, an open UI and a control.
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToClient(SpeakerRoutes.Routes.TYPE, SpeakerRoutes.Routes.CODEC,
            (packet, context) -> context.enqueueWork(() -> SpeakerAudio.routes(packet)));
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC,
            (packet, context) -> context.enqueueWork(() -> VideoClient.receive(packet)));
        registrar.playToServer(Watch.TYPE, Watch.CODEC, (packet, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !allowed(player)) return;
            if (packet.box) {
                if (SpeakerRoutes.hears(player, packet.endpoint)) {
                    watchSource(player, packet.endpoint, packet.revision, packet.sent, false);
                    return;
                }
                var box = SetTopBoxBlockEntity.find(player.serverLevel(), packet.endpoint);
                if (box == null || !near(player, box.getBlockPos())) return;
                subscribe(player, packet.endpoint);
                send(player, packet.endpoint, packet.revision == box.video().revision() ? null : box.video(),
                    packet.sent, null, false);
            } else watch(player, packet.endpoint, packet.revision, packet.sent, false);
        }));
        registrar.playToServer(Control.TYPE, Control.CODEC, (packet, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !allowed(player) || !editable(player)) return;
            var level = player.serverLevel();
            var box = SetTopBoxBlockEntity.find(level, packet.id);
            if (box == null || !box.getBlockPos().equals(packet.pos)
                || !near(player, packet.pos)) return;
            VideoState current = box.video();
            if (packet.revision != current.revision()) {
                send(player, packet.id, current, 0, null, false);
                return;
            }
            VideoState next = current.apply(packet.action, packet.url, packet.value, VideoState.now());
            box.setVideo(next);
            for (ServerPlayer other : level.players()) {
                Viewer viewer = VIEWERS.get(other);
                if (other == player || (viewer != null && viewer.expires.getOrDefault(packet.id, 0L) > VideoState.now()))
                    send(other, packet.id, next, 0, null, false);
            }
        }));
    }

    private static boolean near(ServerPlayer player, BlockPos pos) {
        return player.position().distanceToSqr(SableCompat.toWorldPosition(player.serverLevel(), pos,
            Vec3.atCenterOf(pos))) <= 64;
    }

    private static boolean allowed(ServerPlayer player) {
        return player.isAlive() && VIEWERS.computeIfAbsent(player, ignored -> new Viewer())
            .allow(player.getServer().getTickCount());
    }

    private static boolean editable(ServerPlayer player) {
        return !player.isSpectator() && (player.hasPermissions(2)
            || player.getServer().isSingleplayerOwner(player.getGameProfile()));
    }

    public static void open(ServerPlayer player, SetTopBoxBlockEntity box) {
        subscribe(player, box.getSourceId());
        send(player, box.getSourceId(), box.video(), 0, box.getBlockPos(), editable(player));
    }

    public static void inspect(ServerPlayer player, UUID monitor) {
        watch(player, monitor, -1, 0, true);
    }

    public static void inspectSpeaker(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (level.isLoaded(pos) && near(player, pos) && level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker
                && speaker.getVideoSource() != null)
            inspectSpeakerSource(player, speaker.getVideoSource());
    }

    public static void inspectSpeakerSource(ServerPlayer player, UUID source) {
        watchSource(player, source, -1, 0, true);
    }

    private static void subscribe(ServerPlayer player, UUID id) {
        var leases = VIEWERS.computeIfAbsent(player, ignored -> new Viewer()).expires;
        long now = VideoState.now();
        leases.values().removeIf(expiry -> expiry <= now);
        if (leases.size() < 8 || leases.containsKey(id)) leases.put(id, now + 6000);
    }

    private static void watch(ServerPlayer player, UUID monitor, long revision, long sent, boolean inspect) {
        var level = player.serverLevel();
        var target = MonitorBinding.find(level, monitor);
        if (target == null || CameraViewing.monitorPosition(level, target).distanceToSqr(player.position())
            > CameraViewing.MONITOR_RANGE * CameraViewing.MONITOR_RANGE) return;
        UUID id;
        if (target.placed() != null) {
            if (!target.placed().isVideoSource()) return;
            id = target.placed().getCameraId();
        } else {
            var data = target.info().nbt();
            if (data == null || !data.getBoolean("VideoSource") || !data.hasUUID("CameraId")) return;
            id = data.getUUID("CameraId");
        }
        if (id == null) return;
        watchSource(player, id, revision, sent, inspect);
    }

    @Nullable static VideoState sourceState(ServerLevel level, UUID id) {
        var box = SetTopBoxBlockEntity.find(level, id);
        if (box != null) return box.video();
        var mounted = ContraptionEndpointIndex.setTopBox(level, id);
        return mounted == null || mounted.info().nbt() == null ? null
            : VideoState.read(mounted.info().nbt().getCompound("Video"));
    }

    private static void watchSource(ServerPlayer player, UUID id, long revision, long sent, boolean inspect) {
        VideoState state = sourceState(player.serverLevel(), id);
        if (state == null) return;
        subscribe(player, id);
        send(player, id, revision == state.revision() ? null : state, sent, inspect ? BlockPos.ZERO : null, false);
    }

    private static void send(ServerPlayer player, UUID id, @Nullable VideoState state, long sent,
                             @Nullable BlockPos open, boolean editable) {
        PacketDistributor.sendToPlayer(player, new Snapshot(id, state, VideoState.now(), sent, open, editable));
    }

    private static ResourceLocation key(String name) {
        return ResourceLocation.fromNamespaceAndPath(CreateShiningStage.MOD_ID, name);
    }

    record Watch(UUID endpoint, long revision, long sent, boolean box) implements CustomPacketPayload {
        static final Type<Watch> TYPE = new Type<>(key("video_watch"));
        static final StreamCodec<RegistryFriendlyByteBuf, Watch> CODEC = StreamCodec.of((b, v) -> {
            b.writeUUID(v.endpoint); b.writeLong(v.revision); b.writeLong(v.sent); b.writeBoolean(v.box);
        }, b -> new Watch(b.readUUID(), b.readLong(), b.readLong(), b.readBoolean()));
        @Override public Type<Watch> type() { return TYPE; }
    }

    record Control(BlockPos pos, UUID id, long revision, Action action, String url, long value)
        implements CustomPacketPayload {
        static final Type<Control> TYPE = new Type<>(key("video_control"));
        static final StreamCodec<RegistryFriendlyByteBuf, Control> CODEC = StreamCodec.of((b, v) -> {
            b.writeBlockPos(v.pos); b.writeUUID(v.id); b.writeLong(v.revision);
            b.writeEnum(v.action); b.writeUtf(v.url, 2048); b.writeLong(v.value);
        }, b -> new Control(b.readBlockPos(), b.readUUID(), b.readLong(), b.readEnum(Action.class),
            b.readUtf(2048), b.readLong()));
        @Override public Type<Control> type() { return TYPE; }
    }

    record Snapshot(UUID id, @Nullable VideoState state, long now, long sent, @Nullable BlockPos open,
                    boolean editable) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(key("video_snapshot"));
        static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of((b, v) -> {
            b.writeUUID(v.id); b.writeBoolean(v.state != null);
            if (v.state != null) b.writeNbt(v.state.save());
            b.writeLong(v.now); b.writeLong(v.sent); b.writeBoolean(v.open != null);
            if (v.open != null) b.writeBlockPos(v.open);
            b.writeBoolean(v.editable);
        }, b -> new Snapshot(b.readUUID(), b.readBoolean() ? VideoState.read(b.readNbt()) : null,
            b.readLong(), b.readLong(), b.readBoolean() ? b.readBlockPos() : null, b.readBoolean()));
        @Override public Type<Snapshot> type() { return TYPE; }
    }
}
