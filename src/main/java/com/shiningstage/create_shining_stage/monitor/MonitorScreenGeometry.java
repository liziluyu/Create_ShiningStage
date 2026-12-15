package com.shiningstage.create_shining_stage.monitor;

/** Hard-coded monitor picture apertures measured from the authored north faces in the screen models. */
public final class MonitorScreenGeometry {
    private static final Geometry SINGLE = new Geometry(2, 2, 14, 14, 5, 56, 56);
    private static final Geometry ROW_LEFT = new Geometry(0, 2, 14, 14, 5, 56, 48);
    private static final Geometry ROW_MID = new Geometry(0, 2, 16, 14, 5, 64, 48);
    private static final Geometry ROW_RIGHT = new Geometry(2, 2, 16, 14, 5, 56, 48);
    private static final Geometry COLUMN_BOTTOM = new Geometry(2, 2, 14, 16, 5, 48, 56);
    private static final Geometry COLUMN_MID = new Geometry(2, 0, 14, 16, 5, 48, 64);
    private static final Geometry COLUMN_TOP = new Geometry(2, 0, 14, 14, 5, 48, 56);
    private static final Geometry LEFT = new Geometry(0, 0, 14, 16, 5, 56, 64);
    private static final Geometry RIGHT = new Geometry(2, 0, 16, 16, 5, 56, 64);
    private static final Geometry MID = new Geometry(0, 0, 16, 16, 5, 64, 64);
    private static final Geometry BOTTOM = new Geometry(0, 2, 16, 16, 5, 64, 56);
    private static final Geometry TOP = new Geometry(0, 0, 16, 14, 5, 64, 56);
    private static final Geometry LEFT_BOTTOM = new Geometry(0, 2, 14, 16, 5, 56, 56);
    private static final Geometry RIGHT_BOTTOM = new Geometry(2, 2, 16, 16, 5, 56, 56);
    private static final Geometry LEFT_TOP = new Geometry(0, 0, 14, 14, 5, 56, 56);
    private static final Geometry RIGHT_TOP = new Geometry(2, 0, 16, 14, 5, 56, 56);

    private MonitorScreenGeometry() {
    }

    /**
     * Gets the picture quad for one monitor in a wall. tileX is viewer-left to viewer-right and
     * tileY is bottom to top. Any non-1x1 wall uses the tiled edge/corner apertures, including strips.
     */
    public static Geometry get(int width, int height, int tileX, int tileY) {
        if (width < 1 || height < 1 || tileX < 0 || tileX >= width || tileY < 0 || tileY >= height) {
            throw new IllegalArgumentException("Invalid monitor wall tile");
        }
        boolean left = tileX == 0;
        boolean right = tileX == width - 1;
        boolean bottom = tileY == 0;
        boolean top = tileY == height - 1;

        if (width == 1 && height == 1) return SINGLE;
        if (height == 1) return left ? ROW_LEFT : right ? ROW_RIGHT : ROW_MID;
        if (width == 1) return bottom ? COLUMN_BOTTOM : top ? COLUMN_TOP : COLUMN_MID;
        if (bottom && left) return LEFT_BOTTOM;
        if (bottom && right) return RIGHT_BOTTOM;
        if (top && left) return LEFT_TOP;
        if (top && right) return RIGHT_TOP;
        if (left) return LEFT;
        if (right) return RIGHT;
        if (bottom) return BOTTOM;
        if (top) return TOP;
        return MID;
    }

    /** Pixel dimensions use 16 screen pixels per model UV unit (the full 4-unit center face is 64 px). */
    public record Geometry(float xMin, float yMin, float xMax, float yMax, float z,
                           int pixelWidth, int pixelHeight) {
    }
}

