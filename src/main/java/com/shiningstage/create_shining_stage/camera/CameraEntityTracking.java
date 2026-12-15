package com.shiningstage.create_shining_stage.camera;

import com.shiningstage.create_shining_stage.compat.sable.SableCompat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Utilities for refreshing vanilla entity pairings when camera interest changes. */
public final class CameraEntityTracking {
    private static final Map<ServerPlayer, Interest> INTERESTS = new IdentityHashMap<>();

    private CameraEntityTracking() {}

    public static boolean canSee(ServerPlayer player, Entity entity) {
        Interest interest = INTERESTS.get(player);
        if (interest == null || entity.level() != player.serverLevel()) return false;
        ChunkPos pos = projectedChunk(entity);
        int id = entity.getId();
        boolean desired = CameraChunkSubscriptions.isDesired(player, pos.x, pos.z);
        if (desired) interest.candidates.add(id);
        else interest.candidates.remove(id);
        if (SableCompat.isInPlotGrid(entity.level(), entity.blockPosition()))
            interest.projected.put(id, pos.toLong());
        else interest.projected.remove(id);
        return desired && CameraChunkSubscriptions.contains(player, pos.x, pos.z);
    }

    private static ChunkPos projectedChunk(Entity entity) {
        Vec3 world = SableCompat.toWorldPosition(entity.level(), entity.blockPosition(), entity.position());
        return new ChunkPos(BlockPos.containing(world));
    }

    /** Discover stationary entities only on expansion. Vanilla handles ordinary section crossings. */
    static void changed(ServerPlayer player, boolean expanded) {
        Interest interest = INTERESTS.computeIfAbsent(player, ignored -> new Interest());
        if (expanded) {
            interest.candidates.clear();
            interest.projected.clear();
            registry(player).refreshCameraViewer(player);
        } else {
            refreshCandidates(player, interest);
        }
        if (!CameraChunkSubscriptions.hasSubscription(player)) INTERESTS.remove(player);
    }

    static void packetsSent(ServerPlayer player) {
        Interest interest = INTERESTS.get(player);
        if (interest != null) refreshCandidates(player, interest);
    }

    private static void refreshCandidates(ServerPlayer player, Interest interest) {
        Registry registry = registry(player);
        // updatePlayer calls canSee and can remove the very entry being visited.
        for (int id : Set.copyOf(interest.candidates)) {
            if (!registry.refreshCameraEntity(player, id)) interest.candidates.remove(id);
        }
    }

    /** A Sable plot can move across a world chunk while its local entity section stays fixed. */
    static void updateProjections(ServerPlayer player) {
        Interest interest = INTERESTS.get(player);
        if (interest == null || interest.projected.isEmpty()) return;
        for (int id : Set.copyOf(interest.projected.keySet())) {
            Entity entity = player.serverLevel().getEntity(id);
            if (entity == null || entity.isRemoved()) {
                interest.projected.remove(id);
                interest.candidates.remove(id);
            } else if (projectedChunk(entity).toLong() != interest.projected.get(id)) {
                registry(player).refreshCameraEntity(player, id);
            }
        }
    }

    static void clear(ServerPlayer player) {
        Interest interest = INTERESTS.remove(player);
        if (interest != null && !player.isRemoved()) refreshCandidates(player, interest);
    }

    public static void onEntityLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide || INTERESTS.isEmpty()) return;
        int id = event.getEntity().getId();
        for (Interest interest : INTERESTS.values()) {
            interest.candidates.remove(id);
            interest.projected.remove(id);
        }
    }

    private static Registry registry(ServerPlayer player) {
        return (Registry) player.serverLevel().getChunkSource().chunkMap;
    }

    private static final class Interest {
        final Set<Integer> candidates = new HashSet<>();
        final Map<Integer, Long> projected = new HashMap<>();
    }

    public interface Registry {
        void refreshCameraViewer(ServerPlayer player);
        boolean refreshCameraEntity(ServerPlayer player, int id);
    }

    public interface Tracked { void refreshCameraViewer(ServerPlayer player); }
}
