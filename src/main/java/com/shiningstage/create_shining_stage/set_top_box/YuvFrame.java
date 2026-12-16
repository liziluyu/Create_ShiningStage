package com.shiningstage.create_shining_stage.set_top_box;

import net.minecraft.util.Mth;

/** JCodec uses signed planar 4:2:0. Media Foundation supplies unsigned, interleaved NV12. */
record YuvFrame(long timeMs, int width, int height, int stride, int x, int y,
                byte[] luma, byte[] u, byte[] v, int uvOffset) {
    void scaleRgb(byte[] rgb, int w, int h) {
        boolean nv12 = u == v;
        int dst = 0;
        // The monitor uses the camera FBO's bottom-up UV convention.
        for (int row = h - 1; row >= 0; row--) {
            int sy = y + row * height / h;
            int line = sy * stride;
            int chroma = uvOffset + (sy >> 1) * (nv12 ? stride : stride / 2);
            for (int col = 0; col < w; col++) {
                int sx = x + col * width / w;
                int yy = luma[line + sx];
                int cb, cr;
                if (nv12) {
                    int i = chroma + (sx & ~1);
                    yy &= 255;
                    cb = (u[i] & 255) - 128;
                    cr = (u[i + 1] & 255) - 128;
                } else {
                    int i = chroma + (sx >> 1);
                    yy += 128;
                    cb = u[i];
                    cr = v[i];
                }
                int scaled = 298 * (yy - 16) + 128;
                rgb[dst++] = channel(scaled + 409 * cr);
                rgb[dst++] = channel(scaled - 100 * cb - 208 * cr);
                rgb[dst++] = channel(scaled + 516 * cb);
            }
        }
    }

    private static byte channel(int fixed) {
        return (byte) Mth.clamp(fixed >> 8, 0, 255);
    }
}
