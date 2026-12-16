package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ClientCameraTerrain;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class CameraLevelRendererMixin {
    // Embeddium replaces these entry points and bypasses vanilla's private setSectionDirty.
    @Inject(method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"))
    private void shiningstage$block(BlockPos pos, boolean important, CallbackInfo ci) {
        ClientCameraTerrain.areaChanged(pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1,
            pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void shiningstage$blocks(int x, int y, int z, int x2, int y2, int z2, CallbackInfo ci) {
        ClientCameraTerrain.areaChanged(x, y, z, x2, y2, z2);
    }

    @Inject(method = "setSectionDirtyWithNeighbors", at = @At("HEAD"))
    private void shiningstage$neighbors(int x, int y, int z, CallbackInfo ci) {
        ClientCameraTerrain.areaChanged((x - 1) << 4, (y - 1) << 4, (z - 1) << 4,
            (x + 1) << 4, (y + 1) << 4, (z + 1) << 4);
    }

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void shiningstage$invalidate(int x, int y, int z, boolean important, CallbackInfo ci) {
        ClientCameraTerrain.sectionChanged(x, y, z, important);
    }
}
