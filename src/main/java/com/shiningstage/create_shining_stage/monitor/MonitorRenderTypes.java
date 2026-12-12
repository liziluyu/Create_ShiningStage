package com.shiningstage.create_shining_stage.monitor;

import java.util.function.IntSupplier;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.systems.RenderSystem;

import com.shiningstage.create_shining_stage.CreateShiningStage;

import foundry.veil.api.client.render.VeilRenderBridge;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** Render types for the emissive monitor surface. One instance is owned by each camera feed. */
public final class MonitorRenderTypes {
    private static final ResourceLocation PROGRAM = ResourceLocation.fromNamespaceAndPath(
        CreateShiningStage.MOD_ID, "monitor/monitor");

    private MonitorRenderTypes() { }

    public static RenderType createScreenType(IntSupplier textureId) {
        return RenderType.create("create_shining_stage:monitor_screen", DefaultVertexFormat.POSITION_TEX_COLOR,
                VertexFormat.Mode.QUADS, 256, false, false,
                RenderType.CompositeState.builder()
                    .setShaderState(VeilRenderBridge.shaderState(PROGRAM))
                    .setTextureState(new RenderStateShard.EmptyTextureStateShard(
                        () -> RenderSystem.setShaderTexture(0, textureId.getAsInt()), () -> { }))
                    .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.NO_LIGHTMAP)
                    .setOverlayState(RenderStateShard.NO_OVERLAY)
                    // Combined with MonitorRenderer's world-space separation, this depth bias keeps
                    // the image visible through far-distance quantization and Iris pack jitter. The
                    // opaque aperture uses pack-jittered gl_Position; this Veil quad does not.
                    .setLayeringState(RenderStateShard.POLYGON_OFFSET_LAYERING)
                    .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                    .createCompositeState(false));
    }
}
