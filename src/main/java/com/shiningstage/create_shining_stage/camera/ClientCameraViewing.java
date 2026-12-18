package com.shiningstage.create_shining_stage.camera;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.shiningstage.create_shining_stage.compat.farsight_view.FarsightPreview;
import com.shiningstage.create_shining_stage.registry.StageNetwork;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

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
    private static final Map<CameraSourceKey, VisibleMonitor> SUBSCRIPTIONS = new LinkedHashMap<>();
    private static final Map<UUID, RemotePose> POSES = new HashMap<>();
    private static List<UUID> lastRequest = List.of();
    private static List<CameraViewing.Pose> chunkSources = List.of();
    private static Set<Long> visibleChunks = Set.of();
    private static ClientLevel level;
    private static int ticks;
    private static boolean receivedSnapshot;
    private static long snapshotTick;

    private ClientCameraViewing() {}

    static void request(@Nullable UUID monitorId, CameraSourceKey source, double distanceSquared,
                        @Nullable ClientCameraSources.CameraPose pose, boolean localSource, float aspect) {
        boolean inRange = distanceSquared <= (double) CameraViewing.MONITOR_RANGE * CameraViewing.MONITOR_RANGE;
        boolean stopped = pose != null && pose.range() == 0;
        if ((stopped && localSource) || (!inRange && !localSource)) return;
        // Keep stopped remote lenses eligible for a recovery probe when there is spare capacity.
        int priority = pose == null ? 1 : stopped ? 2 : 0;
        VisibleMonitor candidate = new VisibleMonitor(source, inRange ? monitorId : null, distanceSquared, priority, aspect);
        VISIBLE.merge(source, candidate, VisibleMonitor::merge);
    }

    /** Select once per completed main view. Lease renewals use the latest complete frame. */
    static List<CameraSourceKey> selectSources() {
        List<VisibleMonitor> selected = VISIBLE.values().stream().sorted(PRIORITY)
            .limit(CameraViewing.MAX_CAMERAS).toList();
        VISIBLE.clear();
        SUBSCRIPTIONS.clear();
        for (VisibleMonitor monitor : selected) {
            if (monitor.monitorId() != null) SUBSCRIPTIONS.put(monitor.source(), monitor);
        }
        return selected.stream().filter(candidate -> candidate.priority() == 0)
            .map(VisibleMonitor::source).toList();
    }

    /** A renewal tick can run before the next main view selects a replacement source. */
    static void stopRenewing(CameraSourceKey source) {
        SUBSCRIPTIONS.remove(source);
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (level != minecraft.level) {
            reset();
            level = minecraft.level;
        }
        if (level == null || minecraft.player == null) return;
        ClientCameraPreviews.tick(level);
        if (++ticks % 10 != 0) return;
        List<UUID> request = SUBSCRIPTIONS.values().stream().map(VisibleMonitor::monitorId).toList();
        if (!request.isEmpty() || !lastRequest.isEmpty()) {
            List<CameraChunkMask> missing = chunkSources.stream()
                .filter(pose -> pose.range() > 0 && SUBSCRIPTIONS.keySet().stream()
                    .anyMatch(source -> pose.cameraId().equals(source.cameraId())))
                .map(pose -> CameraChunkMask.collect(pose, key -> visibleChunks.contains(key)
                    && ClientCameraChunks.needsServer(level, key)))
                .filter(mask -> !mask.missing().isEmpty()).toList();
            StageNetwork.CHANNEL.sendToServer(new CameraViewing.Request(request, missing));
        }
        lastRequest = request;
    }

    static void receive(CameraViewing.Snapshot snapshot) {
        ClientLevel current = Minecraft.getInstance().level;
        if (current == null || !snapshot.dimension().equals(current.dimension())) return;
        if (level != current) {
            reset();
            level = current;
        }
        chunkSources = snapshot.allowChunks() ? snapshot.poses() : List.of();
        int reads = snapshot.poses().isEmpty() ? 0 : FarsightPreview.readsPerTick();
        visibleChunks = reads == 0 && chunkSources.isEmpty() ? Set.of() : visibleColumns(current, snapshot.poses());
        ClientCameraPreviews.update(current, visibleChunks, reads);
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

    private static Set<Long> visibleColumns(ClientLevel level, List<CameraViewing.Pose> poses) {
        Map<UUID, CameraFrustum> lenses = new HashMap<>();
        for (CameraViewing.Pose pose : poses) {
            if (pose.range() == 0) continue;
            for (VisibleMonitor monitor : SUBSCRIPTIONS.values()) {
                if (pose.cameraId().equals(monitor.source().cameraId())) {
                    lenses.put(pose.cameraId(), new CameraFrustum(pose.position(), pose.orientation(),
                        pose.range(), monitor.aspect()));
                    break;
                }
            }
        }
        if (lenses.isEmpty()) return Set.of();
        return CameraViewing.footprint(poses, (pose, x, z) -> {
            CameraFrustum lens = lenses.get(pose.cameraId());
            if (lens == null) return false;
            // A remote lens needs its own column to start, even if its near plane crosses a chunk edge.
            if (x == SectionPos.blockToSectionCoord(pose.position().x)
                && z == SectionPos.blockToSectionCoord(pose.position().z)) return true;
            return lens.intersectsColumn(level, x, z);
        });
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
        return ClientCameraChunks.lookup(level, center.toLong()) != null ? sampled : null;
    }

    static boolean unavailable(UUID id) {
        return receivedSnapshot && (level == null || level != Minecraft.getInstance().level
            || level.getGameTime() - snapshotTick >= 40 || !POSES.containsKey(id));
    }

    static void reset() {
        if (level != null && !lastRequest.isEmpty() && Minecraft.getInstance().getConnection() != null)
            StageNetwork.CHANNEL.sendToServer(new CameraViewing.Request(List.of(), List.of()));
        VISIBLE.clear();
        POSES.clear();
        SUBSCRIPTIONS.clear();
        lastRequest = List.of();
        chunkSources = List.of();
        visibleChunks = Set.of();
        level = null;
        ticks = 0;
        receivedSnapshot = false;
        ClientCameraPreviews.clear();
        ClientCameraChunks.clear();
    }

    private record RemotePose(ClientCameraSources.CameraPose from, ClientCameraSources.CameraPose to, long tick) {
        ClientCameraSources.CameraPose sample(long time, float partialTick) {
            if (to.range() == 0) return to;
            double alpha = Math.max(0, Math.min(1, (time - tick + partialTick) / 5.0));
            Vec3 position = from.position().lerp(to.position(), alpha);
            Quaternionf orientation = new Quaternionf(from.orientation()).slerp(to.orientation(), (float) alpha);
            return new ClientCameraSources.CameraPose(position, orientation, to.range());
        }
    }

    private record VisibleMonitor(CameraSourceKey source, @Nullable UUID monitorId, double distanceSquared,
                                  int priority, float aspect) {
        static VisibleMonitor merge(VisibleMonitor a, VisibleMonitor b) {
            VisibleMonitor best = PRIORITY.compare(a, b) <= 0 ? a : b;
            // All feeds use the same vertical FOV. The widest screen includes the narrower views.
            float widest = Math.max(a.aspect, b.aspect);
            return best.aspect == widest ? best
                : new VisibleMonitor(best.source, best.monitorId, best.distanceSquared, best.priority, widest);
        }
    }
}
