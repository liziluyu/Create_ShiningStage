package com.shiningstage.create_shining_stage.monitor;

import java.util.function.IntSupplier;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

import com.shiningstage.create_shining_stage.client.beam.BeamShaders;

import net.minecraft.client.renderer.RenderType;

import net.minecraftforge.fml.ModList;

/** The same colortex0 route as the stage lights, with depth writes for the screen surface. */
public final class MonitorRenderTypes extends RenderType {
    static final RenderType BLANK = createScreenType(() -> 0);
    private static boolean shadowApi = ModList.get().isLoaded("oculus") || ModList.get().isLoaded("iris");

    private MonitorRenderTypes() {
        super("monitor", DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS,
            256, false, false, () -> {}, () -> {});
    }

    public static RenderType createScreenType(IntSupplier texture) {
        return create("create_shining_stage:monitor_screen", DefaultVertexFormat.POSITION_TEX_COLOR,
            VertexFormat.Mode.QUADS, 256, false, false, CompositeState.builder()
                .setShaderState(new ShaderStateShard(BeamShaders::monitor))
                .setTextureState(new EmptyTextureStateShard(
                    () -> RenderSystem.setShaderTexture(0, texture.getAsInt()), () -> {}))
                .setCullState(NO_CULL)
                .setLayeringState(POLYGON_OFFSET_LAYERING)
                .setWriteMaskState(COLOR_DEPTH_WRITE)
                .createCompositeState(false));
    }

    static boolean inShadowPass() {
        if (!shadowApi) return false;
        try {
            return Shadows.active();
        } catch (LinkageError incompatibleVersion) {
            shadowApi = false;
            return false;
        }
    }

    private static class Shadows {
        static boolean active() {
            return net.irisshaders.iris.shadows.ShadowRenderingState.areShadowsCurrentlyBeingRendered();
        }
    }
}
