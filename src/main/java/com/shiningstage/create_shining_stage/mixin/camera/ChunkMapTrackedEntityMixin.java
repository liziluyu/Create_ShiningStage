package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.CameraEntityTracking;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

/** Extends vanilla's normal entity tracking radius for chunks a camera is watching. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class ChunkMapTrackedEntityMixin implements CameraEntityTracking.Tracked {
    @Accessor("entity") protected abstract Entity createShiningStage$entity();
    @Invoker("updatePlayer") protected abstract void createShiningStage$updatePlayer(ServerPlayer player);

    @Override
    public void refreshCameraViewer(ServerPlayer player) { createShiningStage$updatePlayer(player); }

    // Leave Entity.broadcastToPlayer and the normal pairing code intact.
    @ModifyExpressionValue(
        method = "updatePlayer(Lnet/minecraft/server/level/ServerPlayer;)V",
        at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"))
    private int createShiningStage$extendRangeForCamera(int vanillaRange, ServerPlayer player) {
        return CameraEntityTracking.canSee(player, createShiningStage$entity())
            ? Integer.MAX_VALUE
            : vanillaRange;
    }

}
