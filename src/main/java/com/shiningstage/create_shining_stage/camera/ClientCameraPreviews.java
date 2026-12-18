package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.shiningstage.create_shining_stage.compat.farsight_view.FarsightPreview;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;

/** Client-thread demand and completion queue. A pending disk lookup is never a server request. */
final class ClientCameraPreviews {
    private static final int MAX_IN_FLIGHT = 8;
    private static final ArrayDeque<Long> QUEUED = new ArrayDeque<>();
    private static final Map<Long, CompletableFuture<ClientboundLevelChunkWithLightPacket>> READING = new LinkedHashMap<>();
    private static final Set<Long> MISSES = new HashSet<>();
    private static Set<Long> area = Set.of();
    private static int installsPerTick;

    private ClientCameraPreviews() {}

    static void update(ClientLevel level, List<CameraViewing.Pose> poses) {
        installsPerTick = poses.isEmpty() ? 0 : FarsightPreview.readsPerTick();
        area = installsPerTick == 0 ? Set.of() : CameraViewing.footprint(poses);
        ClientCameraChunks.retainPreviews(area);
        MISSES.retainAll(area);
        READING.entrySet().removeIf(entry -> {
            if (area.contains(entry.getKey())) return false;
            entry.getValue().cancel(false);
            return true;
        });
        QUEUED.clear();
        for (long key : area) {
            if (READING.containsKey(key) || MISSES.contains(key)) continue;
            if (ClientCameraChunks.lookup(level, key) == null) QUEUED.addLast(key);
        }
    }

    static boolean missed(long key) {
        return !area.contains(key) || MISSES.contains(key);
    }

    static void invalidateMiss(long key) {
        MISSES.remove(key);
    }

    static void tick(ClientLevel level) {
        if (area.isEmpty()) return;
        int remaining = installsPerTick;
        var iterator = READING.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var read = entry.getValue();
            if (!read.isDone()) continue;
            long key = entry.getKey();
            var packet = read.isCompletedExceptionally() ? null : read.getNow(null);
            if (packet != null && remaining == 0) continue;
            iterator.remove();
            if (ClientCameraChunks.lookup(level, key) != null) continue;
            if (packet == null || !ClientCameraChunks.installPreview(level, key, packet)) MISSES.add(key);
            if (packet != null) remaining--;
        }
        while (READING.size() < MAX_IN_FLIGHT && !QUEUED.isEmpty()) {
            long key = QUEUED.removeFirst();
            if (ClientCameraChunks.lookup(level, key) != null) continue;
            READING.put(key, FarsightPreview.read(level, key));
        }
    }

    static void clear() {
        READING.values().forEach(read -> read.cancel(false));
        READING.clear();
        QUEUED.clear();
        MISSES.clear();
        area = Set.of();
    }
}
