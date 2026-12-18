package com.shiningstage.create_shining_stage.cold_spark_machine;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

import com.shiningstage.create_shining_stage.client.BeamShaders;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

public final class ColdSparkRenderTypes extends RenderType {
    // Keep all three stage shader JSONs on vanilla's shared blend mode. In 1.20.1 a change
    // from opaque to a custom mode can make later shaders override the HUD vignette's blend.
    private static final TransparencyStateShard SPARK_BLEND = new TransparencyStateShard(
            "create_shining_stage:spark_additive", () -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            }, () -> {
                RenderSystem.disableBlend();
                RenderSystem.defaultBlendFunc();
            });

    public static final RenderType SPRAY = create("create_shining_stage:cold_spark",
            DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS, 256, false, true,
            CompositeState.builder()
                    .setShaderState(new ShaderStateShard(BeamShaders::coldSpark))
                    .setTextureState(new TextureStateShard(new ResourceLocation("create_shining_stage", "textures/particle/cold_spark.png"), false, false))
                    .setTransparencyState(SPARK_BLEND)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOutputState(PARTICLES_TARGET)
                    .createCompositeState(false));
    private ColdSparkRenderTypes() { super("create_shining_stage:cold_spark_state", DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS, 256, false, true, () -> {}, () -> {}); }
}
