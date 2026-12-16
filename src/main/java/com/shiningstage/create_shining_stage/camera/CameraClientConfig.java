package com.shiningstage.create_shining_stage.camera;

import net.minecraftforge.common.ForgeConfigSpec;

/** Client-side limits for rendering remote camera feeds. */
public final class CameraClientConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.IntValue CAPTURES_PER_FRAME = BUILDER
        .comment("Total camera world renders allowed per frame across all monitor sizes.")
        .defineInRange("cameraCapturesPerFrame", 2, 1, 8);

    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private CameraClientConfig() {}
}
