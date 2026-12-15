package com.shiningstage.create_shining_stage.compat.iris;

import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLLoader;

/** Client-only scoped pipeline override for Veil camera feeds when Iris is installed. */
public final class IrisCameraRenderState {
    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);
    private static boolean initialized;

    private IrisCameraRenderState() {
    }

    public static void onClientSetup(FMLClientSetupEvent event) {
        // Construct the pipeline before world workers start, while Iris can update its mesh settings.
        if (FMLLoader.getLoadingModList().getModFileById("iris") != null) {
            event.enqueueWork(IrisCameraRenderState::initialize);
        }
    }

    private static void initialize() {
        com.mojang.blaze3d.systems.RenderSystem.assertOnRenderThread();
        if (initialized) return;
        IrisPipelineHolder.initialize();
        initialized = true;
    }

    public static Object pipeline() {
        return IrisPipelineHolder.PIPELINE;
    }

    public static boolean isActive() {
        return DEPTH.get() > 0;
    }

    public static Scope open() {
        com.mojang.blaze3d.systems.RenderSystem.assertOnRenderThread();
        if (!initialized) return Scope.NOOP;
        float darknessLightFactor = IrisPipelineHolder.darknessLightFactor();
        DEPTH.set(DEPTH.get() + 1);
        return new Scope(true, darknessLightFactor);
    }

    private static final class IrisPipelineHolder {
        private static final net.irisshaders.iris.pipeline.VanillaRenderingPipeline PIPELINE =
            new net.irisshaders.iris.pipeline.VanillaRenderingPipeline();

        private static float darknessLightFactor() {
            return net.irisshaders.iris.uniforms.CapturedRenderingState.INSTANCE.getDarknessLightFactor();
        }

        private static void darknessLightFactor(float value) {
            net.irisshaders.iris.uniforms.CapturedRenderingState.INSTANCE.setDarknessLightFactor(value);
        }

        private static void initialize() {
            // Trigger this holder only after the Iris presence check and on the render thread.
        }
    }

    public static final class Scope implements AutoCloseable {
        private static final Scope NOOP = new Scope(false, 0.0F);
        private boolean active;
        private final float darknessLightFactor;

        private Scope(boolean active, float darknessLightFactor) {
            this.active = active;
            this.darknessLightFactor = darknessLightFactor;
        }

        @Override
        public void close() {
            if (!active) return;
            active = false;
            try {
                IrisPipelineHolder.darknessLightFactor(darknessLightFactor);
            } finally {
                int depth = DEPTH.get() - 1;
                if (depth <= 0) DEPTH.remove();
                else DEPTH.set(depth);
            }
        }
    }
}
