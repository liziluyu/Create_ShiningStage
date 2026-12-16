package com.shiningstage.create_shining_stage.camera;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/** Utilities for refreshing vanilla entity pairings when camera interest changes. */
public final class CameraEntityTracking {
    private static final Map<ServerPlayer, Interest> INTERESTS = new IdentityHashMap<>();

    private CameraEntityTracking() {}

    public static boolean canSee(ServerPlayer player, Entity entity) {
        Interest interest = INTERESTS.get(player);
        if (interest == null || entity.level() != player.serverLevel()) return false;
        ChunkPos pos = entity.chunkPosition();
        int id = entity.getId();
        boolean desired = CameraChunkSubscriptions.isDesired(player, pos.x, pos.z);
        if (desired) interest.candidates.add(id);
        else interest.candidates.remove(id);
        return desired && CameraChunkSubscriptions.contains(player, pos.x, pos.z);
    }

    /** Discover stationary entities only on expansion. Vanilla handles ordinary section crossings. */
    static void changed(ServerPlayer player, boolean expanded) {
        Interest interest = INTERESTS.computeIfAbsent(player, ignored -> new Interest());
        if (expanded) {
            interest.candidates.clear();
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

    static void clear(ServerPlayer player) {
        Interest interest = INTERESTS.remove(player);
        if (interest != null && !player.isRemoved()) refreshCandidates(player, interest);
    }

    public static void onEntityLeave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide || INTERESTS.isEmpty()) return;
        int id = event.getEntity().getId();
        for (Interest interest : INTERESTS.values()) {
            interest.candidates.remove(id);
        }
    }

    private static Registry registry(ServerPlayer player) {
        return (Registry) player.serverLevel().getChunkSource().chunkMap;
    }

    private static final class Interest {
        final Set<Integer> candidates = new HashSet<>();
    }

    public interface Registry {
        int createShiningStage$viewDistance();
        void refreshCameraViewer(ServerPlayer player);
        boolean refreshCameraEntity(ServerPlayer player, int id);
    }

    public interface Tracked { void refreshCameraViewer(ServerPlayer player); }
}
