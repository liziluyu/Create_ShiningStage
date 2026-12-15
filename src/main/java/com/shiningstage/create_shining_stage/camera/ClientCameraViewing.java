package com.shiningstage.create_shining_stage.camera;

import java.util.HashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/** Renews visible-screen leases even before their remote camera chunk has arrived. */
public final class ClientCameraViewing {
    private static final Comparator<VisibleMonitor> PRIORITY = Comparator
        .comparingInt(VisibleMonitor::priority)
        .thenComparingDouble(VisibleMonitor::distanceSquared)
        .thenComparing(VisibleMonitor::source, CameraSourceKey.ORDER)
        .thenComparing(VisibleMonitor::monitorId, Comparator.nullsLast(UUID::compareTo));
    private static final Map<CameraSourceKey, VisibleMonitor> VISIBLE = new HashMap<>();
    private static List<UUID> subscriptions = List.of();
    private static final Map<UUID, RemotePose> POSES = new HashMap<>();
    private static List<UUID> lastRequest = List.of();
    private static ClientLevel level;
    private static int ticks;
    private static boolean receivedSnapshot;
    private static long snapshotTick;

    private ClientCameraViewing() {}

    static void request(@Nullable UUID monitorId, CameraSourceKey source, double distanceSquared,
                        @Nullable ClientCameraSources.CameraPose pose, boolean localSource) {
        boolean inRange = distanceSquared <= (double) CameraViewing.MONITOR_RANGE * CameraViewing.MONITOR_RANGE;
        boolean stopped = pose != null && pose.range() == 0;
        if ((stopped && localSource) || (!inRange && !localSource)) return;
        // Keep stopped remote lenses eligible for a recovery probe when there is spare capacity.
        int priority = pose == null ? 1 : stopped ? 2 : 0;
        VisibleMonitor candidate = new VisibleMonitor(source, inRange ? monitorId : null, distanceSquared, priority);
        VisibleMonitor old = VISIBLE.get(source);
        if (old == null || PRIORITY.compare(candidate, old) < 0) VISIBLE.put(source, candidate);
    }

    /** Select once per completed main view. Lease renewals use the latest complete frame. */
    static List<CameraSourceKey> selectSources() {
        List<VisibleMonitor> selected = VISIBLE.values().stream().sorted(PRIORITY)
            .limit(CameraViewing.MAX_CAMERAS).toList();
        VISIBLE.clear();
        subscriptions = selected.stream().map(VisibleMonitor::monitorId)
            .filter(java.util.Objects::nonNull).toList();
        return selected.stream().filter(candidate -> candidate.priority() == 0)
            .map(VisibleMonitor::source).toList();
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (level != minecraft.level) {
            reset();
            level = minecraft.level;
        }
        if (level == null || minecraft.player == null || ++ticks % 10 != 0) return;
        List<UUID> request = subscriptions;
        if (!request.isEmpty() || !lastRequest.isEmpty()) PacketDistributor.sendToServer(new CameraViewing.Request(request));
        lastRequest = request;
    }

    static void receive(CameraViewing.Snapshot snapshot) {
        ClientLevel current = Minecraft.getInstance().level;
        if (current == null || !snapshot.dimension().equals(current.dimension())) return;
        if (level != current) {
            reset();
            level = current;
        }
        if (snapshot.updateChunks()) ClientCameraChunks.update(snapshot.chunks());
        receivedSnapshot = true;
        snapshotTick = current.getGameTime();
        Map<UUID, RemotePose> updated = new HashMap<>();
        for (CameraViewing.Pose pose : snapshot.poses()) {
            RemotePose previous = POSES.get(pose.cameraId());
            ClientCameraSources.CameraPose to = new ClientCameraSources.CameraPose(
                pose.position(), pose.orientation(), pose.range());
            ClientCameraSources.CameraPose from = previous == null || previous.to().range() == 0 || pose.range() == 0
                ? to
                : previous.sample(current.getGameTime(), 0);
            updated.put(pose.cameraId(), new RemotePose(from, to, current.getGameTime()));
        }
        POSES.clear();
        POSES.putAll(updated);
    }

    @Nullable
    static ClientCameraSources.CameraPose pose(UUID id, float partialTick) {
        RemotePose pose = POSES.get(id);
        if (level != Minecraft.getInstance().level || level == null || pose == null
            || level.getGameTime() - pose.tick >= 40) return null;
        ClientCameraSources.CameraPose sampled = pose.sample(level.getGameTime(), partialTick);
        // An off marker is control state, not a request to keep its physical camera chunk loaded.
        if (sampled.range() == 0) return sampled;
        ChunkPos center = new ChunkPos(BlockPos.containing(sampled.position()));
        return level.getChunkSource().getChunk(center.x, center.z, ChunkStatus.FULL, false) != null ? sampled : null;
    }

    static boolean unavailable(UUID id) {
        return receivedSnapshot && (level == null || level != Minecraft.getInstance().level
            || level.getGameTime() - snapshotTick >= 40 || !POSES.containsKey(id));
    }

    static void reset() {
        if (level != null && !lastRequest.isEmpty() && Minecraft.getInstance().getConnection() != null)
            PacketDistributor.sendToServer(new CameraViewing.Request(List.of()));
        VISIBLE.clear();
        POSES.clear();
        subscriptions = List.of();
        lastRequest = List.of();
        level = null;
        ticks = 0;
        receivedSnapshot = false;
        ClientCameraChunks.clear();
    }

    private record RemotePose(ClientCameraSources.CameraPose from, ClientCameraSources.CameraPose to, long tick) {
        ClientCameraSources.CameraPose sample(long time, float partialTick) {
            if (to.range() == 0) return to;
            double alpha = Math.clamp((time - tick + partialTick) / 5.0, 0, 1);
            Vec3 position = from.position().lerp(to.position(), alpha);
            Quaternionf orientation = new Quaternionf(from.orientation()).slerp(to.orientation(), (float) alpha);
            return new ClientCameraSources.CameraPose(position, orientation, to.range());
        }
    }

    private record VisibleMonitor(CameraSourceKey source, @Nullable UUID monitorId, double distanceSquared, int priority) {}
}
