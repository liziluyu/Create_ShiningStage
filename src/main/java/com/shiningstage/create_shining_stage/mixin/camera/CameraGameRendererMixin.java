package com.shiningstage.create_shining_stage.mixin.camera;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
abstract class CameraGameRendererMixin {
    // Veil and individual lightmapped render types both fetch the map through this getter.
    @ModifyReturnValue(method = "lightTexture()Lnet/minecraft/client/renderer/LightTexture;", at = @At("RETURN"))
    private LightTexture shiningstage$cameraLight(LightTexture original) {
        LightTexture cameraLight = ClientCameraFeeds.activeCameraLight();
        return cameraLight != null ? cameraLight : original;
    }

    // The player's boss overlay otherwise darkens both the lightmap and the fog color.
    @ModifyReturnValue(method = "getDarkenWorldAmount(F)F", at = @At("RETURN"))
    private float shiningstage$skipBossDarkening(float original) {
        return ClientCameraFeeds.activeCameraLight() != null ? 0.0F : original;
    }
}
