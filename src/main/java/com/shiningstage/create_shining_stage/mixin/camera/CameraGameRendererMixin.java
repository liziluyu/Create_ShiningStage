package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.CameraScene;
import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class CameraGameRendererMixin {
    @Inject(method = "lightTexture", at = @At("HEAD"), cancellable = true)
    private void shiningstage$lightmap(CallbackInfoReturnable<LightTexture> cir) {
        LightTexture light = ClientCameraFeeds.activeCameraLight();
        if (light != null) cir.setReturnValue(light);
    }

    @Inject(method = "getMainCamera", at = @At("HEAD"), cancellable = true)
    private void shiningstage$lens(CallbackInfoReturnable<Camera> cir) {
        Camera lens = CameraScene.activeCamera();
        if (lens != null) cir.setReturnValue(lens);
    }
}
