package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import com.shiningstage.create_shining_stage.compat.distanthorizons.DhTemporalHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.objectweb.asm.Opcodes;

/** Prevents DH's shared eight-frame TAA projection jitter from affecting camera feeds. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.terrain.GlDhTerrainShaderProgram_neoforge",
       remap = false)
public abstract class DistantHorizonsTemporalJitterMixin {
    private static final String FRAME_INDEX =
        "Lcom/seibel/distanthorizons/common/render/openGl/terrain/GlDhTerrainShaderProgram_neoforge;frameIndexMod8:I";

    // DH increments this field before uploading the phase. Keep the main view's shared phase untouched
    // for every camera pass, including the Iris path which writes -1 instead of incrementing.
    @WrapWithCondition(method = "fillUniformData(Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiRenderParam;)V",
        at = @At(value = "FIELD", target = FRAME_INDEX, opcode = Opcodes.PUTFIELD), require = 0, remap = false)
    private boolean createShiningStage$keepMainFrameIndex(@Coerce Object instance, int value) {
        return CameraPerspectiveContext.current() == null || !DhTemporalHooks.ready();
    }

    // The final read is the value uploaded as uFrameMod8. -1 disables DH's clip-space jitter shader branch.
    @ModifyExpressionValue(method = "fillUniformData(Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiRenderParam;)V",
        at = @At(value = "FIELD", target = FRAME_INDEX, opcode = Opcodes.GETFIELD, ordinal = 2),
        require = 0, remap = false)
    private int createShiningStage$disableCameraJitter(int original) {
        return CameraPerspectiveContext.current() == null || !DhTemporalHooks.ready() ? original : -1;
    }
}
