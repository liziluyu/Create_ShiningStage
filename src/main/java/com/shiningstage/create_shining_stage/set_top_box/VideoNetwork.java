package com.shiningstage.create_shining_stage.set_top_box;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.SpeakerBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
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

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        new ResourceLocation(CreateShiningStage.MOD_ID, "video"), () -> "1", "1"::equals, "1"::equals);

    public static void register() {
        CHANNEL.messageBuilder(SpeakerRoutes.Routes.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(SpeakerRoutes.Routes::encode).decoder(SpeakerRoutes.Routes::decode)
            .consumerMainThread((packet, context) -> SpeakerAudio.routes(packet)).add();
        CHANNEL.messageBuilder(Snapshot.class, 1, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(Snapshot::encode).decoder(Snapshot::decode)
            .consumerMainThread((packet, context) -> VideoClient.receive(packet)).add();
        CHANNEL.messageBuilder(Watch.class, 2, NetworkDirection.PLAY_TO_SERVER)
            .encoder(Watch::encode).decoder(Watch::decode)
            .consumerMainThread((packet, context) -> receiveWatch(packet, context.get().getSender())).add();
        CHANNEL.messageBuilder(Control.class, 3, NetworkDirection.PLAY_TO_SERVER)
            .encoder(Control::encode).decoder(Control::decode)
            .consumerMainThread((packet, context) -> receiveControl(packet, context.get().getSender())).add();
    }

    static void sendToServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }

    static void sendToPlayer(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    private static void receiveWatch(Watch packet, @Nullable ServerPlayer player) {
        if (player == null || !allowed(player)) return;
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
    }

    private static void receiveControl(Control packet, @Nullable ServerPlayer player) {
        if (player == null || !allowed(player) || !editable(player)) return;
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
    }

    private static boolean near(ServerPlayer player, BlockPos pos) {
        return player.position().distanceToSqr(Vec3.atCenterOf(pos)) <= 64;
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
        if (level.hasChunkAt(pos) && near(player, pos) && level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker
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
        sendToPlayer(player, new Snapshot(id, state, VideoState.now(), sent, open, editable));
    }

    record Watch(UUID endpoint, long revision, long sent, boolean box) {
        void encode(FriendlyByteBuf b) {
            b.writeUUID(endpoint);
            b.writeLong(revision);
            b.writeLong(sent);
            b.writeBoolean(box);
        }

        static Watch decode(FriendlyByteBuf b) {
            return new Watch(b.readUUID(), b.readLong(), b.readLong(), b.readBoolean());
        }
    }

    record Control(BlockPos pos, UUID id, long revision, Action action, String url, long value) {
        void encode(FriendlyByteBuf b) {
            b.writeBlockPos(pos);
            b.writeUUID(id);
            b.writeLong(revision);
            b.writeEnum(action);
            b.writeUtf(url, 2048);
            b.writeLong(value);
        }

        static Control decode(FriendlyByteBuf b) {
            return new Control(b.readBlockPos(), b.readUUID(), b.readLong(), b.readEnum(Action.class),
                b.readUtf(2048), b.readLong());
        }
    }

    record Snapshot(UUID id, @Nullable VideoState state, long now, long sent, @Nullable BlockPos open,
                    boolean editable) {
        void encode(FriendlyByteBuf b) {
            b.writeUUID(id);
            b.writeBoolean(state != null);
            if (state != null) b.writeNbt(state.save());
            b.writeLong(now);
            b.writeLong(sent);
            b.writeBoolean(open != null);
            if (open != null) b.writeBlockPos(open);
            b.writeBoolean(editable);
        }

        static Snapshot decode(FriendlyByteBuf b) {
            return new Snapshot(b.readUUID(), b.readBoolean() ? VideoState.read(b.readNbt()) : null,
                b.readLong(), b.readLong(), b.readBoolean() ? b.readBlockPos() : null, b.readBoolean());
        }
    }
}
