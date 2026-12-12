package com.shiningstage.create_shining_stage.mixin.camera.iris;

import com.shiningstage.create_shining_stage.compat.iris.IrisCameraRenderState;
import com.shiningstage.create_shining_stage.compat.sodium.SodiumFeedShaderCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.Coerce;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer", remap = false)
public abstract class SodiumFeedShaderRendererMixin {
    @Inject(method = "compileProgram", at = @At("HEAD"), cancellable = true, remap = false)
    private void createShiningStage$compileFeedProgram(@Coerce Object options,
            CallbackInfoReturnable<Object> cir) {
        if (IrisCameraRenderState.isActive()) {
            Object program = SodiumFeedShaderCompat.compileFeedProgram(this, options);
            if (program != null) cir.setReturnValue(program);
        }
    }
}
