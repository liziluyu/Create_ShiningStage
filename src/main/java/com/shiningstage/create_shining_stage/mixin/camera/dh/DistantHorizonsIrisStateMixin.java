package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shiningstage.create_shining_stage.compat.distanthorizons.CameraDhCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps DH's shader-pack cache check stable while the camera feed uses Iris' vanilla pipeline. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
public abstract class DistantHorizonsIrisStateMixin {
    @Shadow(remap = false)
    private boolean irisShadersEnabledLastFrame;

    @ModifyExpressionValue(method = "renderLodLayer", at = @At(value = "INVOKE",
        target = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/modAccessor/IIrisAccessor;isShaderPackInUse()Z"),
        remap = false)
    private boolean createShiningStage$keepIrisStateForCamera(boolean original) {
        return CameraDhCompat.shaderPackInUse(original, irisShadersEnabledLastFrame);
    }
}
