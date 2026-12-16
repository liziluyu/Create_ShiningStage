package com.shiningstage.create_shining_stage.camera;

/** Shared camera range bounds, independent of installed rendering mods. */
public final class CameraRange {
    public static final int MIN = 0;
    public static final int DEFAULT = 4;
    public static final int MAX_VANILLA = 8;
    public static final int MAX = 32;

    private CameraRange() {}

    /** Clamp any stored, synchronized, or rendered range to the shared 0..32 setting. */
    public static int clamp(int range) {
        return Math.max(MIN, Math.min(MAX, range));
    }

}
