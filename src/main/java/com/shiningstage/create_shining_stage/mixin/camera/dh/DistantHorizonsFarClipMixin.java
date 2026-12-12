package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.shiningstage.create_shining_stage.compat.distanthorizons.CameraDhCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps DH's configured LOD far plane inside the active camera feed's projection. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.util.RenderUtil", remap = false)
public abstract class DistantHorizonsFarClipMixin {
    @ModifyReturnValue(method = "getFarClipPlaneDistanceInBlocks", at = @At("RETURN"), remap = false)
    private static float createShiningStage$limitCameraFarClip(float original) {
        return CameraDhCompat.limitFarClip(original);
    }
}
