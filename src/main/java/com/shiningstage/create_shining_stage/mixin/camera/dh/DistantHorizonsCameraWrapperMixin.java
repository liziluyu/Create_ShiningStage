package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.shiningstage.create_shining_stage.compat.distanthorizons.CameraDhCompat;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.awt.Color;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Supplies the active off-screen view to DH 3.3.x instead of its main-camera wrapper. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper_neoforge",
       remap = false)
public abstract class DistantHorizonsCameraWrapperMixin {
    @ModifyExpressionValue(method = {"getCameraExactPosition", "getLookAtVector", "getFogColor",
        "getSkyColor", "isFogStateSpecial"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;getMainCamera()Lnet/minecraft/client/Camera;"),
        remap = false)
    private Camera createShiningStage$camera(Camera original) {
        return CameraDhCompat.cameraOrMain(original);
    }

    @Inject(method = "getFogColor", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$fogColor(float partialTick, CallbackInfoReturnable<Color> cir) {
        Color fog = CameraDhCompat.currentFogColor();
        if (fog != null) cir.setReturnValue(fog);
    }

    @Inject(method = "playerHasBlindingEffect", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$noLocalPlayerEffect(CallbackInfoReturnable<Boolean> cir) {
        if (CameraPerspectiveContext.current() != null) cir.setReturnValue(false);
    }

    @Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$renderDistance(CallbackInfoReturnable<Integer> cir) {
        int renderDistance = CameraDhCompat.renderDistance();
        if (renderDistance >= 0) cir.setReturnValue(renderDistance);
    }
}
