package com.shiningstage.create_shining_stage.mixin.camera.iris;

import com.shiningstage.create_shining_stage.compat.sodium.SodiumFeedShaderCompat;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader", remap = false)
public abstract class SodiumFeedShaderLoaderMixin {
    @Inject(method = "getShaderSource", at = @At("RETURN"), cancellable = true, remap = false)
    private static void createShiningStage$patchFeedShaders(ResourceLocation id,
            CallbackInfoReturnable<String> cir) {
        if ("sodium".equals(id.getNamespace())) {
            cir.setReturnValue(SodiumFeedShaderCompat.patchShaderSource(id.getPath(), cir.getReturnValue()));
        }
    }
}
