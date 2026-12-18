package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.shiningstage.create_shining_stage.Config;
import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.monitor.MonitorWall;
import com.shiningstage.create_shining_stage.registry.StageNetwork;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import io.netty.handler.codec.DecoderException;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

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

    public static void receiveRequest(Request request, java.util.function.Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) return;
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
            old.masks = Config.ALLOW_CAMERA_CHUNK_REQUESTS.get() ? request.masks() : List.of();
            old.lastReceived = tick;
        });
        context.setPacketHandled(true);
    }

    public static void receiveSnapshot(Snapshot snapshot, java.util.function.Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientCameraViewing.receive(snapshot));
        context.setPacketHandled(true);
    }

    public static void receiveBatch(ChunkBatch batch, java.util.function.Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ClientCameraChunks.receive(batch));
        context.setPacketHandled(true);
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || WATCHERS.isEmpty()) return;
        boolean allowChunks = Config.ALLOW_CAMERA_CHUNK_REQUESTS.get();
        int serverTick = event.getServer().getTickCount();
        Map<Source, Pose> sharedPoses = new HashMap<>();
        var iterator = WATCHERS.values().iterator();
        while (iterator.hasNext()) {
            Watch watch = iterator.next();
            ServerPlayer player = watch.player;
            if (player.serverLevel() != watch.level || !player.isAlive()
                || player.getServer().getPlayerList().getPlayer(player.getUUID()) != player
                || serverTick - watch.lastReceived > 40) {
                iterator.remove();
                clear(player, true);
                continue;
            }
            if (!allowChunks) {
                watch.masks = List.of();
                CameraChunkSubscriptions.clearPlayer(player);
            }
            if (serverTick % 5 == 0) {
                List<Pose> snapshotPoses = new ArrayList<>();
                Set<UUID> cameras = new LinkedHashSet<>();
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
                }
                StageNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new Snapshot(watch.level.dimension(), allowChunks, snapshotPoses));
                if (allowChunks) {
                    // A client mask can only narrow the server's independently authorized footprint.
                    Set<Long> requested = watch.masks.isEmpty() ? Set.of()
                        : footprint(snapshotPoses, (pose, x, z) -> watch.needs(x, z));
                    CameraChunkSubscriptions.update(player, requested, serverTick);
                }
            }
        }
        if (allowChunks) CameraChunkSubscriptions.tick(serverTick, Config.CAMERA_CHUNK_BUDGET_PER_TICK.get());
    }

    @FunctionalInterface
    interface ColumnFilter {
        boolean includes(Pose pose, int x, int z);
    }

    /** Interleave the two lenses from the centre out, deduplicating any overlap. */
    static Set<Long> footprint(List<Pose> poses, ColumnFilter filter) {
        Set<Long> keys = new LinkedHashSet<>();
        for (int r = 0; r <= MAX_CHUNK_RADIUS; r++) {
            for (Pose pose : poses) {
                if (pose.range() == 0 || r > chunkRadius(pose.range())) continue;
                ChunkPos center = new ChunkPos(BlockPos.containing(pose.position()));
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == r && filter.includes(pose, center.x + dx, center.z + dz))
                            keys.add(ChunkPos.asLong(center.x + dx, center.z + dz));
                    }
                }
            }
        }
        return keys;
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

    private static void clear(ServerPlayer player, boolean hadWatch) {
        boolean subscribed = CameraChunkSubscriptions.hasSubscription(player);
        if (!hadWatch && !subscribed) return;
        StageNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Snapshot(player.serverLevel().dimension(), false, List.of()));
        CameraChunkSubscriptions.clearPlayer(player);
    }

    public static Vec3 monitorPosition(ServerLevel level, MonitorBinding.Target target) {
        if (target.placed() != null) return Vec3.atCenterOf(target.placed().getBlockPos());
        return target.entity().toGlobalVector(Vec3.atCenterOf(target.localPos()), 1);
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
            return pose(id, aperture,
                aperture.add(facing.getStepX(), facing.getStepY(), facing.getStepZ()),
                aperture.add(0, 1, 0), range);
        }
        var endpoint = ContraptionEndpointIndex.camera(level, id);
        if (endpoint == null) return null;
        var mounted = endpoint.entity();
        var info = endpoint.info();
        int range = info.nbt() == null ? CameraRange.DEFAULT : CameraBlockEntity.readRange(info.nbt());
        if (!isStreamingRange(range)) return stoppedPose(id);
        Direction facing = info.state().getValue(CameraBlock.FACING);
        Vec3 aperture = Vec3.atCenterOf(info.pos()).add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.51));
        return pose(id, mountedPoint(mounted, aperture),
            mountedPoint(mounted, aperture.add(facing.getStepX(), facing.getStepY(), facing.getStepZ())),
            mountedPoint(mounted, aperture.add(0, 1, 0)), range);
    }

    private static Vec3 mountedPoint(AbstractContraptionEntity entity, Vec3 local) {
        return entity.toGlobalVector(local, 1);
    }

    private static Pose stoppedPose(UUID id) {
        return new Pose(id, Vec3.ZERO, new Quaternionf(0, 0, 0, 1), 0);
    }

    /** Camera chunks plus one border chunk; larger ranges can use additional locally available terrain. */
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

    private static int count(FriendlyByteBuf buf, int max) {
        int count = buf.readVarInt();
        if (count < 0 || count > max) throw new DecoderException("Camera subscription count exceeds limit");
        return count;
    }

    public record Request(List<UUID> monitors, List<CameraChunkMask> masks) {
        public static void encode(Request value, FriendlyByteBuf buf) {
            buf.writeVarInt(value.monitors().size());
            value.monitors().forEach(buf::writeUUID);
            buf.writeVarInt(value.masks().size());
            value.masks().forEach(mask -> mask.write(buf));
        }
        public static Request decode(FriendlyByteBuf buf) {
            List<UUID> ids = new ArrayList<>();
            for (int i = count(buf, MAX_CAMERAS); i > 0; i--) ids.add(buf.readUUID());
            List<CameraChunkMask> masks = new ArrayList<>();
            for (int i = count(buf, MAX_CAMERAS); i > 0; i--) masks.add(CameraChunkMask.read(buf));
            return new Request(List.copyOf(ids), List.copyOf(masks));
        }
    }

    /** A batch announces the following vanilla full packets, or releases camera-only copies. */
    public record ChunkBatch(ResourceKey<Level> dimension, boolean adding, List<Long> chunks) {
        public static void encode(ChunkBatch value, FriendlyByteBuf buf) {
            buf.writeResourceLocation(value.dimension().location());
            buf.writeBoolean(value.adding());
            buf.writeVarInt(value.chunks().size());
            value.chunks().forEach(buf::writeLong);
        }
        public static ChunkBatch decode(FriendlyByteBuf buf) {
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
            boolean adding = buf.readBoolean();
            List<Long> chunks = new ArrayList<>();
            for (int i = count(buf, MAX_CHUNKS); i > 0; i--) chunks.add(buf.readLong());
            return new ChunkBatch(dimension, adding, List.copyOf(chunks));
        }
    }

    public record Pose(UUID cameraId, Vec3 position, Quaternionf orientation, int range) {}
    private record Source(ServerLevel level, UUID cameraId) {}
    public record Snapshot(ResourceKey<Level> dimension, boolean allowChunks, List<Pose> poses) {
        public static void encode(Snapshot value, FriendlyByteBuf buf) {
            buf.writeResourceLocation(value.dimension().location());
            buf.writeBoolean(value.allowChunks());
            buf.writeVarInt(value.poses().size());
            for (Pose pose : value.poses()) {
                buf.writeUUID(pose.cameraId());
                buf.writeDouble(pose.position().x); buf.writeDouble(pose.position().y); buf.writeDouble(pose.position().z);
                buf.writeFloat(pose.orientation().x); buf.writeFloat(pose.orientation().y);
                buf.writeFloat(pose.orientation().z); buf.writeFloat(pose.orientation().w);
                buf.writeVarInt(CameraRange.clamp(pose.range()));
            }
        }
        public static Snapshot decode(FriendlyByteBuf buf) {
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
            boolean allowChunks = buf.readBoolean();
            List<Pose> poses = new ArrayList<>();
            for (int i = count(buf, MAX_CAMERAS); i > 0; i--) poses.add(new Pose(buf.readUUID(),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                new Quaternionf(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()),
                CameraRange.clamp(buf.readVarInt())));
            return new Snapshot(dimension, allowChunks, List.copyOf(poses));
        }
    }

    private static final class Watch {
        final ServerPlayer player;
        final ServerLevel level;
        List<UUID> monitors = List.of();
        long lastReceived;
        List<CameraChunkMask> masks = List.of();
        Watch(ServerPlayer player) { this.player = player; this.level = player.serverLevel(); }

        boolean needs(int x, int z) {
            for (CameraChunkMask mask : masks)
                if (mask.needs(x, z)) return true;
            return false;
        }
    }
}
