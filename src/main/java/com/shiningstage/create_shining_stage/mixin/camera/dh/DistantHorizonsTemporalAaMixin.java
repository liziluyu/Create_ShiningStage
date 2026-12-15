package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import com.shiningstage.create_shining_stage.compat.distanthorizons.DhTemporalHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/** Keeps DH's global temporal-AA history reserved for the main view. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.LodRenderer", remap = false)
public abstract class DistantHorizonsTemporalAaMixin {
    private static final String AA_CONFIG =
        "Lcom/seibel/distanthorizons/core/config/Config$Client$Advanced$Graphics;enableAntiAliasing:Lcom/seibel/distanthorizons/core/config/types/ConfigEntry;";
    private static final String AA_RENDER =
        "Lcom/seibel/distanthorizons/core/wrapperInterfaces/render/renderPass/IDhAntiAliasRenderer;render(Lcom/seibel/distanthorizons/core/render/RenderParams;)V";

    // This is DH's AA gate only in renderTerrain. Suppress its TAA renderer while a remote view is active,
    // without mutating the player's setting or the singleton history buffers used by the main view.
    @ModifyExpressionValue(
        method = "renderTerrain(Lcom/seibel/distanthorizons/core/render/RenderParams;Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V",
        at = @At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z"),
        slice = @Slice(
            from = @At(value = "FIELD", target = AA_CONFIG, opcode = org.objectweb.asm.Opcodes.GETSTATIC),
            to = @At(value = "INVOKE", target = AA_RENDER)
        ),
        require = 0,
        remap = false
    )
    private boolean createShiningStage$skipCameraTaa(boolean original) {
        return (CameraPerspectiveContext.current() == null || !DhTemporalHooks.ready()) && original;
    }
}
