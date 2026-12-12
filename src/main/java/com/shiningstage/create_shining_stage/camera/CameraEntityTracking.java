package com.shiningstage.create_shining_stage.camera;

import com.shiningstage.create_shining_stage.compat.sable.SableCompat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Utilities for refreshing vanilla entity pairings when camera interest changes. */
public final class CameraEntityTracking {
    private CameraEntityTracking() {}

    public static boolean canSee(ServerPlayer player, Entity entity) {
        Vec3 world = SableCompat.toWorldPosition(entity.level(), entity.blockPosition(), entity.position());
        ChunkPos pos = new ChunkPos(BlockPos.containing(world));
        return CameraChunkSubscriptions.contains(player, pos.x, pos.z);
    }

    /**
     * Re-evaluates tracked entities for this player immediately after their camera subscriptions
     * change. The injected registry updates pairings without changing player chunk tickets.
     */
    public static void refresh(ServerPlayer player) {
        ((Registry) player.serverLevel().getChunkSource().chunkMap).refreshCameraViewer(player);
    }

    public interface Registry { void refreshCameraViewer(ServerPlayer player); }
    public interface Tracked { void refreshCameraViewer(ServerPlayer player); }
}
