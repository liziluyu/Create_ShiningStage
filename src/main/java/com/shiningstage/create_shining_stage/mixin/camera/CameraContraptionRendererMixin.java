package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;

import com.simibubi.create.content.contraptions.render.ContraptionEntityRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

@Mixin(value = ContraptionEntityRenderer.class, remap = false)
abstract class CameraContraptionRendererMixin {
    // The camera has no Flywheel frame. Use Create's ordinary structure draw for this pass.
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE",
        target = "Ldev/engine_room/flywheel/api/visualization/VisualizationManager;supportsVisualization(Lnet/minecraft/world/level/LevelAccessor;)Z"),
        require = 0)
    private boolean shiningstage$drawStructure(boolean enabled) {
        return enabled && !ClientCameraFeeds.isRenderingCamera();
    }
}
