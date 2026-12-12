package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.shiningstage.create_shining_stage.compat.distanthorizons.CameraDhCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Avoids invoking DH when the camera's vanilla chunks already cover its entire range. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
public abstract class DistantHorizonsShortRangeMixin {
    @Inject(method = "renderLods", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$skipLods(CallbackInfo ci) {
        if (CameraDhCompat.shouldSkipLods()) ci.cancel();
    }

    @Inject(method = "renderDeferredLodsForShaders", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$skipDeferredLods(CallbackInfo ci) {
        if (CameraDhCompat.shouldSkipLods()) ci.cancel();
    }

    @Inject(method = "renderFadeOpaque", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$skipOpaqueFade(CallbackInfo ci) {
        if (CameraDhCompat.shouldSkipLods()) ci.cancel();
    }

    @Inject(method = "renderFadeTransparent", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$skipTransparentFade(CallbackInfo ci) {
        if (CameraDhCompat.shouldSkipLods()) ci.cancel();
    }
}
