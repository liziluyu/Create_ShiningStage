package com.shiningstage.create_shining_stage.camera;

import com.shiningstage.create_shining_stage.mixin.camera.FogRendererAccessor;

/** Vanilla interpolates underwater biome colors using one global five-second transition. */
record CameraFogHistory(int target, int previous, long changedAt) {
    static final CameraFogHistory EMPTY = new CameraFogHistory(-1, -1, -1L);

    static CameraFogHistory capture() {
        return new CameraFogHistory(FogRendererAccessor.getTargetBiomeFog(),
            FogRendererAccessor.getPreviousBiomeFog(), FogRendererAccessor.getBiomeChangedTime());
    }

    void restore() {
        FogRendererAccessor.setTargetBiomeFog(target);
        FogRendererAccessor.setPreviousBiomeFog(previous);
        FogRendererAccessor.setBiomeChangedTime(changedAt);
    }
}
