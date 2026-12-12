package com.shiningstage.create_shining_stage.compat.distanthorizons;

import com.mojang.blaze3d.systems.RenderSystem;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import com.shiningstage.create_shining_stage.camera.CameraRange;
import java.awt.Color;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/** Camera values for Distant Horizons 3.3.x's automatic LevelRenderer pass. */
public final class CameraDhCompat {
    private CameraDhCompat() {
    }

    public static Camera cameraOrMain(Camera original) {
        Camera camera = CameraPerspectiveContext.currentCamera();
        return camera == null ? original : camera;
    }

    @Nullable
    public static Color currentFogColor() {
        if (CameraPerspectiveContext.current() == null) return null;
        // LevelRenderer has already set the correct remote-view fog before DH's section-layer hook.
        // Re-running FogRenderer.setupColor would reintroduce the local player's darkness amount.
        float[] fog = RenderSystem.getShaderFogColor();
        return new Color(clamp(fog[0]), clamp(fog[1]), clamp(fog[2]));
    }

    public static int renderDistance() {
        CameraPerspectiveContext.Snapshot view = CameraPerspectiveContext.current();
        if (view == null) return -1;
        Minecraft minecraft = Minecraft.getInstance();
        int availableVanillaRange = minecraft.options.getEffectiveRenderDistance();
        // DH uses this value for its near-plane/vanilla handoff. A 32-chunk value here would
        // suppress LOD through the whole gap between the remote vanilla radius and camera range.
        return Math.min(Math.min(view.rangeChunks(), CameraRange.MAX_VANILLA), availableVanillaRange);
    }

    public static float limitFarClip(float original) {
        CameraPerspectiveContext.Snapshot view = CameraPerspectiveContext.current();
        if (view == null || view.rangeChunks() <= 0) return original;
        // Veil builds the feed projection with far = renderDistance * 16 + 16. Keep DH's own
        // configured far limit when shorter, but never let its fog/LOD pass exceed this feed.
        return Math.min(original, view.rangeChunks() * 16.0F + 16.0F);
    }

    public static boolean shouldSkipLods() {
        CameraPerspectiveContext.Snapshot view = CameraPerspectiveContext.current();
        return view != null && view.rangeChunks() <= Math.min(CameraRange.MAX_VANILLA,
            Minecraft.getInstance().options.getEffectiveRenderDistance());
    }

    public static boolean rejectIdentityViewMatrix(boolean equalsIdentity) {
        return equalsIdentity && CameraPerspectiveContext.currentCamera() == null;
    }

    public static boolean shaderPackInUse(boolean actual, boolean cached) {
        return CameraPerspectiveContext.current() == null ? actual : cached;
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }
}
