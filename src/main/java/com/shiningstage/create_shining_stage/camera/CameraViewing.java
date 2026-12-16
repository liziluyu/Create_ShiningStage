package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.compat.sable.SableCompat;
import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.monitor.MonitorWall;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Server-authorized camera interests. No player position changes and no chunk tickets. */
public final class CameraViewing {
    public static final int MAX_CAMERAS = 2;
    public static final int MAX_CHUNK_RADIUS = CameraRange.MAX_VANILLA + 1;
    public static final int MAX_CHUNKS = MAX_CAMERAS * (MAX_CHUNK_RADIUS * 2 + 1) * (MAX_CHUNK_RADIUS * 2 + 1);
    public static final int MONITOR_RANGE = 96;
    private static final Map<UUID, Watch> WATCHERS = new HashMap<>();
    private static final Map<UUID, Long> REQUESTS = new HashMap<>();

    private CameraViewing() {}

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (player.getServer().getPlayerList().getPlayer(player.getUUID()) != player) return;
            long tick = player.getServer().getTickCount();
            Watch old = WATCHERS.get(player.getUUID());
            if (request.monitors().isEmpty()) {
                // A stop is immediate when it changes state and idempotent when repeated.
                if ((old != null && old.player == player) || CameraChunkSubscriptions.hasSubscription(player)) remove(player);
                return;
            }
            // At most one request per five ticks; the client normally renews every ten ticks.
            Long lastRequest = REQUESTS.get(player.getUUID());
            if (lastRequest != null && tick - lastRequest < 5) return;
            REQUESTS.put(player.getUUID(), tick);
            if (old == null || old.player != player || old.level != player.serverLevel()) {
                if (old != null) remove(old.player);
                old = new Watch(player);
                WATCHERS.put(player.getUUID(), old);
            }
            old.monitors = List.copyOf(new LinkedHashSet<>(request.monitors()));
            old.lastReceived = tick;
        }));
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC,
            (snapshot, context) -> context.enqueueWork(() -> ClientCameraViewing.receive(snapshot)));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        Map<Source, Pose> sharedPoses = new HashMap<>();
        var iterator = WATCHERS.values().iterator();
        while (iterator.hasNext()) {
            Watch watch = iterator.next();
            ServerPlayer player = watch.player;
            long serverTick = player.getServer().getTickCount();
            if (player.serverLevel() != watch.level || !player.isAlive()
                || player.getServer().getPlayerList().getPlayer(player.getUUID()) != player
                || serverTick - watch.lastReceived > 40) {
                iterator.remove();
                clear(player, true);
                continue;
            }
            if (serverTick % 5 == 0) {
                List<Pose> poses = new ArrayList<>();
                List<Pose> snapshotPoses = new ArrayList<>();
                Set<UUID> cameras = new LinkedHashSet<>();
                Set<Long> candidates = new LinkedHashSet<>();
                for (UUID monitorId : watch.monitors) {
                    MonitorBinding.Target monitor = MonitorBinding.find(watch.level, monitorId);
                    if (monitor == null || monitorPosition(watch.level, monitor).distanceToSqr(player.position()) > MONITOR_RANGE * MONITOR_RANGE) continue;
                    if (monitor.placed() != null && !MonitorWall.find(watch.level, monitor.placed().getBlockPos()).fullyLoaded()) continue;
                    net.minecraft.core.GlobalPos source;
                    UUID cameraId;
                    if (monitor.placed() != null) {
                        if (monitor.placed().isVideoSource()) continue;
                        source = monitor.placed().getCamera();
                        cameraId = monitor.placed().getCameraId();
                    } else {
                        var data = monitor.info().nbt();
                        if (data == null || data.getBoolean("VideoSource") || !data.hasUUID("CameraId") || !data.contains("Camera")) continue;
                        source = net.minecraft.core.GlobalPos.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, data.get("Camera"))
                            .result().orElse(null);
                        cameraId = data.getUUID("CameraId");
                    }
                    if (source == null || cameraId == null || !source.dimension().equals(watch.level.dimension())
                        || !cameras.add(cameraId)) continue;
                    Source key = new Source(watch.level, cameraId);
                    if (!sharedPoses.containsKey(key)) sharedPoses.put(key, cameraPose(watch.level, source.pos(), cameraId));
                    Pose pose = sharedPoses.get(key);
                    if (pose == null) continue;
                    snapshotPoses.add(pose);
                    if (!isStreamingRange(pose.range())) continue;
                    poses.add(pose);
                    ChunkPos center = new ChunkPos(BlockPos.containing(pose.position()));
                    int chunkRadius = chunkRadius(pose.range());
                    for (int x = center.x - chunkRadius; x <= center.x + chunkRadius; x++) {
                        for (int z = center.z - chunkRadius; z <= center.z + chunkRadius; z++) {
                            candidates.add(ChunkPos.asLong(x, z));
                        }
                    }
                }
                watch.poses = List.copyOf(poses);
                // Only vanilla-ready chunks enter the shared sender queue; readiness is retried every five ticks.
                Set<Long> ready = CameraChunkSubscriptions.readyChunks(player, candidates);
                boolean chunksChanged = !ready.equals(watch.desired);
                PacketDistributor.sendToPlayer(player, new Snapshot(watch.level.dimension(), chunksChanged,
                    chunksChanged ? ready : Set.of(), snapshotPoses));
                if (chunksChanged) {
                    CameraChunkSubscriptions.update(player, ready);
                    watch.desired = ready;
                    watch.sent = CameraChunkSubscriptions.sentChunks(player);
                } else {
                    CameraEntityTracking.updateProjections(player);
                }
            }
            if (watch.sent.size() < watch.desired.size() && CameraChunkSubscriptions.sentStateChanged(player, watch.sent)) {
                watch.sent = CameraChunkSubscriptions.sentChunks(player);
                CameraEntityTracking.packetsSent(player);
            }
        }
    }

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            remove(player);
            REQUESTS.remove(player.getUUID());
        }
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) remove(player);
    }

    public static void onClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) remove(player);
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        for (Watch watch : WATCHERS.values()) CameraChunkSubscriptions.clearPlayer(watch.player);
        WATCHERS.clear();
        REQUESTS.clear();
    }

    private static void remove(ServerPlayer player) {
        Watch watch = WATCHERS.get(player.getUUID());
        boolean hadWatch = watch != null && watch.player == player;
        if (hadWatch) WATCHERS.remove(player.getUUID());
        clear(player, hadWatch);
    }

    public static boolean isNearRemoteView(ServerPlayer player, Vec3 position, double range) {
        Watch watch = WATCHERS.get(player.getUUID());
        if (watch == null || watch.player != player || watch.level != player.serverLevel()
            || player.getServer().getTickCount() - watch.lastReceived > 40) return false;
        for (Pose pose : watch.poses) if (pose.position().distanceToSqr(position) <= range * range) return true;
        return false;
    }

    private static void clear(ServerPlayer player, boolean hadWatch) {
        boolean subscribed = CameraChunkSubscriptions.hasSubscription(player);
        if (!hadWatch && !subscribed) return;
        PacketDistributor.sendToPlayer(player, new Snapshot(player.serverLevel().dimension(), true, Set.of(), List.of()));
        CameraChunkSubscriptions.clearPlayer(player);
    }

    public static Vec3 monitorPosition(ServerLevel level, MonitorBinding.Target target) {
        if (target.placed() != null) return SableCompat.toWorldPosition(level, target.placed().getBlockPos(), Vec3.atCenterOf(target.placed().getBlockPos()));
        Vec3 local = target.entity().toGlobalVector(Vec3.atCenterOf(target.localPos()), 1);
        return SableCompat.toWorldPosition(level, target.entity().blockPosition(), local);
    }

    @Nullable
    private static Pose cameraPose(ServerLevel level, BlockPos hint, UUID id) {
        CameraBlockEntity camera = CameraBlockEntity.find(level, id);
        if (camera == null) {
            net.minecraft.world.level.chunk.LevelChunk loaded = level.getChunkSource().getChunkNow(hint.getX() >> 4, hint.getZ() >> 4);
            if (loaded != null && loaded.getBlockEntity(hint) instanceof CameraBlockEntity atHint
                && id.equals(atHint.getCameraId())) camera = atHint;
        }
        if (camera != null) {
            int range = camera.getRange();
            if (!isStreamingRange(range)) return stoppedPose(id);
            BlockPos pos = camera.getBlockPos();
            Direction facing = camera.getBlockState().getValue(CameraBlock.FACING);
            Vec3 aperture = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.51));
            return pose(id, SableCompat.toWorldPosition(level, pos, aperture),
                SableCompat.toWorldPosition(level, pos, aperture.add(facing.getStepX(), 0, facing.getStepZ())),
                SableCompat.toWorldPosition(level, pos, aperture.add(0, 1, 0)), range);
        }
        var endpoint = ContraptionEndpointIndex.camera(level, id);
        if (endpoint == null) return null;
        var mounted = endpoint.entity();
        var info = endpoint.info();
        int range = CameraBlockEntity.readRange(info.nbt());
        if (!isStreamingRange(range)) return stoppedPose(id);
        Direction facing = info.state().getValue(CameraBlock.FACING);
        Vec3 aperture = Vec3.atCenterOf(info.pos()).add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.51));
        return pose(id, mountedPoint(level, mounted, aperture),
            mountedPoint(level, mounted, aperture.add(facing.getStepX(), 0, facing.getStepZ())),
            mountedPoint(level, mounted, aperture.add(0, 1, 0)), range);
    }

    private static Vec3 mountedPoint(ServerLevel level, AbstractContraptionEntity entity, Vec3 local) {
        return SableCompat.toWorldPosition(level, entity.blockPosition(), entity.toGlobalVector(local, 1));
    }

    private static Pose stoppedPose(UUID id) {
        return new Pose(id, Vec3.ZERO, new Quaternionf(0, 0, 0, 1), 0);
    }

    /** Camera chunks plus one border chunk; server work stays bounded even for LOD clients. */
    public static int chunkRadius(int range) {
        return isStreamingRange(range) ? Math.min(CameraRange.clamp(range), CameraRange.MAX_VANILLA) + 1 : 0;
    }

    static boolean isStreamingRange(int range) {
        return range > 0;
    }

    private static Pose pose(UUID id, Vec3 origin, Vec3 ahead, Vec3 above, int range) {
        Vector3f forward = new Vector3f((float) (ahead.x - origin.x), (float) (ahead.y - origin.y), (float) (ahead.z - origin.z)).normalize();
        Vector3f up = new Vector3f((float) (above.x - origin.x), (float) (above.y - origin.y), (float) (above.z - origin.z)).normalize();
        Vector3f right = new Vector3f(forward).cross(up).normalize();
        up.set(right).cross(forward).normalize();
        return new Pose(id, origin, new Quaternionf().setFromUnnormalized(new Matrix3f()
            .setColumn(0, right).setColumn(1, up).setColumn(2, new Vector3f(forward).negate())),
            CameraRange.clamp(range));
    }

    private static int count(RegistryFriendlyByteBuf buf, int max) {
        int count = buf.readVarInt();
        if (count < 0 || count > max) throw new DecoderException("Camera subscription count exceeds limit");
        return count;
    }

    public record Request(List<UUID> monitors) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreateShiningStage.MOD_ID, "camera_view_request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.monitors().size());
            value.monitors().forEach(buf::writeUUID);
        }, buf -> {
            List<UUID> ids = new ArrayList<>();
            for (int i = count(buf, MAX_CAMERAS); i > 0; i--) ids.add(buf.readUUID());
            return new Request(List.copyOf(ids));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Pose(UUID cameraId, Vec3 position, Quaternionf orientation, int range) {}
    private record Source(ServerLevel level, UUID cameraId) {}
    public record Snapshot(ResourceKey<Level> dimension, boolean updateChunks, Set<Long> chunks, List<Pose> poses) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreateShiningStage.MOD_ID, "camera_view_snapshot"));
        static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeResourceLocation(value.dimension().location());
            buf.writeBoolean(value.updateChunks());
            buf.writeVarInt(value.chunks().size());
            value.chunks().forEach(buf::writeLong);
            buf.writeVarInt(value.poses().size());
            for (Pose pose : value.poses()) {
                buf.writeUUID(pose.cameraId());
                buf.writeDouble(pose.position().x); buf.writeDouble(pose.position().y); buf.writeDouble(pose.position().z);
                buf.writeFloat(pose.orientation().x); buf.writeFloat(pose.orientation().y);
                buf.writeFloat(pose.orientation().z); buf.writeFloat(pose.orientation().w);
                buf.writeVarInt(CameraRange.clamp(pose.range()));
            }
        }, buf -> {
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
            boolean update = buf.readBoolean();
            Set<Long> chunks = new LinkedHashSet<>();
            for (int i = count(buf, MAX_CHUNKS); i > 0; i--) chunks.add(buf.readLong());
            List<Pose> poses = new ArrayList<>();
            for (int i = count(buf, MAX_CAMERAS); i > 0; i--) poses.add(new Pose(buf.readUUID(),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                new Quaternionf(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()),
                CameraRange.clamp(buf.readVarInt())));
            return new Snapshot(dimension, update, Set.copyOf(chunks), List.copyOf(poses));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static final class Watch {
        final ServerPlayer player;
        final ServerLevel level;
        List<UUID> monitors = List.of();
        long lastReceived;
        Set<Long> desired = Set.of();
        Set<Long> sent = Set.of();
        List<Pose> poses = List.of();
        Watch(ServerPlayer player) { this.player = player; this.level = player.serverLevel(); }
    }
}
