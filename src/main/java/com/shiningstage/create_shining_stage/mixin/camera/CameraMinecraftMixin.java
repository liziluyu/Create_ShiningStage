package com.shiningstage.create_shining_stage.mixin.camera;

import com.mojang.blaze3d.pipeline.RenderTarget;

import com.shiningstage.create_shining_stage.camera.CameraScene;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class CameraMinecraftMixin {
    // Fabulous transparency targets belong to the main window, never the small camera texture.
    @Inject(method = "useShaderTransparency", at = @At("HEAD"), cancellable = true)
    private static void shiningstage$directTransparency(CallbackInfoReturnable<Boolean> cir) {
        if (CameraScene.activeCamera() != null) cir.setReturnValue(false);
    }

    @Inject(method = "getMainRenderTarget", at = @At("HEAD"), cancellable = true)
    private void shiningstage$target(CallbackInfoReturnable<RenderTarget> cir) {
        RenderTarget target = CameraScene.activeTarget();
        if (target != null) cir.setReturnValue(target);
    }
}
