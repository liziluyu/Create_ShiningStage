package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.CameraScene;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

// Flywheel's API delegates this query to a runtime-only implementation.
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.impl.FlwApiLinkImpl", remap = false)
abstract class CameraFlywheelMixin {
    // No Flywheel instance pass runs in a camera target. Let both kinetic block entities
    // and contraptions use their ordinary renderers without changing the world's manager.
    @ModifyReturnValue(method = "supportsVisualization(Lnet/minecraft/world/level/LevelAccessor;)Z", at = @At("RETURN"))
    private boolean shiningstage$useCameraRenderers(boolean enabled) {
        return enabled && CameraScene.activeCamera() == null;
    }
}
