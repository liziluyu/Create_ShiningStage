package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shiningstage.create_shining_stage.compat.distanthorizons.CameraDhCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Allows a valid identity view matrix for the straight-ahead camera in DH 3.3.x. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.RenderParams", remap = false)
public abstract class DistantHorizonsIdentityViewMatrixMixin {
    private static final String MATRIX_EQUALS =
        "Lcom/seibel/distanthorizons/api/objects/math/DhApiMat4f;equals(Ljava/lang/Object;)Z";

    // DH 3.3.3 getValidationErrorMessage compares DH MVM against IDENTITY first (ordinal 0),
    // then EMPTY (ordinal 1). Only neutralize the IDENTITY rejection for an active camera pass.
    @ModifyExpressionValue(method = "getValidationErrorMessage", at = @At(value = "INVOKE",
        target = MATRIX_EQUALS, ordinal = 0), require = 0, remap = false)
    private boolean createShiningStage$allowDhIdentityView(boolean equalsIdentity) {
        return CameraDhCompat.rejectIdentityViewMatrix(equalsIdentity);
    }

    // The corresponding MC MVM checks follow in the same order: IDENTITY (ordinal 2), EMPTY (ordinal 3).
    @ModifyExpressionValue(method = "getValidationErrorMessage", at = @At(value = "INVOKE",
        target = MATRIX_EQUALS, ordinal = 2), require = 0, remap = false)
    private boolean createShiningStage$allowMcIdentityView(boolean equalsIdentity) {
        return CameraDhCompat.rejectIdentityViewMatrix(equalsIdentity);
    }
}
