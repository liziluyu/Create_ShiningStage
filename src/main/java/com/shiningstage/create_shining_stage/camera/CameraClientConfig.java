package com.shiningstage.create_shining_stage.camera;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class CameraClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.IntValue CAPTURES_PER_FRAME = BUILDER
        .comment("Total camera world renders allowed per frame across all monitor sizes.")
        .defineInRange("cameraCapturesPerFrame", 2, 1, 8);

    public static final ModConfigSpec.DoubleValue IRIS_ALPHA_CUTOFF = BUILDER
        .comment("Camera cutout threshold when Iris extended vertices lack Sodium material data.")
        .defineInRange("cameraIrisAlphaCutoff", 0.1, 0.0, 1.0);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private CameraClientConfig() {}
}
