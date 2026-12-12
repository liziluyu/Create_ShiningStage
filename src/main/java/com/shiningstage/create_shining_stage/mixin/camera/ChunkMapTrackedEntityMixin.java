package com.shiningstage.create_shining_stage.mixin.camera;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shiningstage.create_shining_stage.camera.CameraChunkSubscriptions;
import com.shiningstage.create_shining_stage.camera.CameraEntityTracking;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Extends vanilla's normal entity tracking radius for chunks a camera is watching. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class ChunkMapTrackedEntityMixin implements CameraEntityTracking.Tracked {
    @Shadow @Final Entity entity;
    @Shadow public abstract void updatePlayer(ServerPlayer player);

    @Override
    public void refreshCameraViewer(ServerPlayer player) { updatePlayer(player); }

    /**
     * Vanilla caps the effective range by the player's view distance. A camera subscription makes
     * that cap irrelevant for this entity's chunk; the following isChunkTracked expression still
     * requires the ordinary chunk tracker or the explicit camera subscription.
     */
    @ModifyExpressionValue(
        method = "updatePlayer",
        at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"))
    private int createShiningStage$extendRangeForCamera(int vanillaRange, ServerPlayer player) {
        return CameraEntityTracking.canSee(player, entity)
            ? Integer.MAX_VALUE
            : vanillaRange;
    }

    @ModifyExpressionValue(
        method = "updatePlayer",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkMap;isChunkTracked(Lnet/minecraft/server/level/ServerPlayer;II)Z"))
    private boolean createShiningStage$allowCameraChunk(boolean vanillaTracked, ServerPlayer player) {
        return vanillaTracked || CameraEntityTracking.canSee(player, entity);
    }
}
