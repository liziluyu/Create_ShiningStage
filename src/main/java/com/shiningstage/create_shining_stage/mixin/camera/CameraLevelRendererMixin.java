package com.shiningstage.create_shining_stage.mixin.camera;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class CameraLevelRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void shiningstage$capturePerspectiveCamera(DeltaTracker deltaTracker, boolean renderBlockOutline,
                                                        Camera camera, GameRenderer gameRenderer,
                                                        LightTexture lightTexture, org.joml.Matrix4f pose,
                                                        org.joml.Matrix4f projection, CallbackInfo ci) {
        if (CameraPerspectiveContext.current() != null)
            CameraPerspectiveContext.attachCamera(camera);
    }

    // Leave the dimension's own fog intact.
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;shouldCreateWorldFog()Z"))
    private boolean shiningstage$skipBossFog(boolean original) {
        return original && ClientCameraFeeds.activeCameraLight() == null;
    }
}
