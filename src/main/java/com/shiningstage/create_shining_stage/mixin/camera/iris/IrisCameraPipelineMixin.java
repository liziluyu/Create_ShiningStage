package com.shiningstage.create_shining_stage.mixin.camera.iris;

import java.util.Optional;

import com.shiningstage.create_shining_stage.compat.iris.IrisCameraRenderState;
import net.irisshaders.iris.pipeline.PipelineManager;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PipelineManager.class, remap = false)
public abstract class IrisCameraPipelineMixin {
    @Inject(method = "preparePipeline", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$useVanillaForCamera(NamespacedId dimension,
            CallbackInfoReturnable<WorldRenderingPipeline> cir) {
        if (IrisCameraRenderState.isActive()) {
            cir.setReturnValue((WorldRenderingPipeline) IrisCameraRenderState.pipeline());
        }
    }

    @Inject(method = "getPipelineNullable", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$useVanillaForCameraNullable(
            CallbackInfoReturnable<WorldRenderingPipeline> cir) {
        if (IrisCameraRenderState.isActive()) {
            cir.setReturnValue((WorldRenderingPipeline) IrisCameraRenderState.pipeline());
        }
    }

    @Inject(method = "getPipeline", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$useVanillaForCameraOptional(
            CallbackInfoReturnable<Optional<WorldRenderingPipeline>> cir) {
        if (IrisCameraRenderState.isActive()) {
            cir.setReturnValue(Optional.of((WorldRenderingPipeline) IrisCameraRenderState.pipeline()));
        }
    }
}
