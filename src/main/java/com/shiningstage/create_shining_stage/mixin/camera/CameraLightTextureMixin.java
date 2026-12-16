package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;

import net.minecraft.client.renderer.LightTexture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

/** Keep vanilla sky, block light and dimension adjustments on the camera's own lightmap. */
@Mixin(LightTexture.class)
abstract class CameraLightTextureMixin {
    // Both NIGHT_VISION and CONDUIT_POWER are read directly from Minecraft.player.
    @ModifyExpressionValue(method = "updateLightTexture(F)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/player/LocalPlayer;hasEffect(Lnet/minecraft/world/effect/MobEffect;)Z"))
    private boolean shiningstage$skipPlayerVision(boolean original) {
        return original && (Object) this != ClientCameraFeeds.activeCameraLight();
    }

    // Darkness reduces gamma and adds a pulse. Both use this same input.
    @ModifyExpressionValue(method = "updateLightTexture(F)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LightTexture;getDarknessGamma(F)F"))
    private float shiningstage$skipPlayerDarkness(float original) {
        return (Object) this == ClientCameraFeeds.activeCameraLight() ? 0.0F : original;
    }
}
