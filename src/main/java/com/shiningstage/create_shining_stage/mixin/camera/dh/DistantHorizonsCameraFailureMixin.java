package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** DH catches render exceptions internally, potentially skipping its render pass cleanup. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
public abstract class DistantHorizonsCameraFailureMixin {
    @WrapWithCondition(method = "renderLodLayer(Z)V", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
        target = "Lcom/seibel/distanthorizons/core/api/internal/ClientApi;rendererDisabledBecauseOfExceptions:Z"),
        require = 0, remap = false)
    private boolean shiningstage$observeRendererFailure(@Coerce Object instance, boolean disabled) {
        if (disabled) CameraPerspectiveContext.reportFailure("DH disabled its renderer during a camera pass");
        return true; // Preserve both DH's exception handling and its normal re-enable path.
    }
}
