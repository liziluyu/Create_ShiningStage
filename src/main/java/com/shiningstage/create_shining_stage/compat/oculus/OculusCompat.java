package com.shiningstage.create_shining_stage.compat.oculus;

import java.util.concurrent.atomic.AtomicBoolean;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;

import net.minecraftforge.fml.ModList;

/** Optional-mod gate kept free of Iris types so installations without Oculus can load safely. */
public final class OculusCompat {
    private static final boolean LOADED = ModList.get().isLoaded("oculus") || ModList.get().isLoaded("iris");
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    private static boolean shadowApi = LOADED;

    private OculusCompat() {
    }

    static void apply(BeamShaderInstance shader) {
        // The feed already owns its color and depth targets. Never route it into the player view.
        if (ClientCameraFeeds.isRenderingCamera()) return;
        if (!LOADED) return;
        try {
            OculusIntegration.apply(shader);
        } catch (LinkageError | RuntimeException exception) {
            warnOnce(exception);
        }
    }

    static void restore(BeamShaderInstance shader) {
        if (!shader.isRouted()) {
            return;
        }
        try {
            // The route only exists after the optional integration has loaded successfully.
            OculusIntegration.restore(shader);
        } catch (LinkageError | RuntimeException exception) {
            shader.recoverFramebufferBindings();
            warnOnce(exception);
        }
    }

    static void warnOnce(Throwable exception) {
        if (WARNED.compareAndSet(false, true)) {
            CreateShiningStage.LOGGER.warn("Oculus beam target routing is unavailable; Oculus routing is disabled",
                    exception);
        }
    }

    static void warnOnce(String message) {
        if (WARNED.compareAndSet(false, true)) {
            CreateShiningStage.LOGGER.warn(message);
        }
    }

    public static boolean inShadowPass() {
        if (!shadowApi) return false;
        try {
            return Shadows.active();
        } catch (LinkageError incompatibleVersion) {
            shadowApi = false;
            return false;
        }
    }

    private static final class Shadows {
        static boolean active() {
            return net.irisshaders.iris.shadows.ShadowRenderingState.areShadowsCurrentlyBeingRendered();
        }
    }
}
