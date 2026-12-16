package com.shiningstage.create_shining_stage.monitor;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Shared camera and video surface budget. Video targets need color only. */
public final class MonitorResolution {
    private MonitorResolution() {}
    public static final int PIXELS_PER_BLOCK = 64;
    public static final int MAX_FEEDS = 8;
    private static final long MAX_TARGET_PIXELS = 8L * 1024 * 1024;

    public interface Target {
        int width();
        int height();
    }

    /** A tiled wall loses eight pixels at each outside edge. Only screen_single uses a 56px square. */
    public static int pixelSize(int blocks, int otherAxisBlocks) {
        return blocks == 1 && otherAxisBlocks == 1 ? 56 : blocks * PIXELS_PER_BLOCK - 16;
    }

    public static int pixelOffset(int tile) {
        return tile == 0 ? 0 : tile * PIXELS_PER_BLOCK - 8;
    }

    /**
     * The budget counts target pixels. Each camera pixel has color and depth
     * attachments in both front/back targets (about 16 bytes total). Veil's shared extras are
     * outside this mod's framebuffer budget. Dimensions only change when the active request set
     * or a request's logical dimensions change.
     */
    public static Map<Target, AllocationSize> allocateSizes(List<Target> active, int maxTexture) {
        Map<Target, AllocationSize> result = new HashMap<>();
        long remaining = MAX_TARGET_PIXELS;
        int remainingCount = active.size();
        for (Target key : active.stream()
            .sorted(Comparator.comparingLong(key -> (long) key.width() * key.height())).toList()) {
            long requestedArea = (long) key.width() * key.height();
            long fairShare = remainingCount == 0 ? 0 : remaining / remainingCount;
            long allowedArea = Math.min(requestedArea, fairShare);
            double scale = Math.min(1.0, Math.sqrt((double) allowedArea / requestedArea));
            scale = Math.min(scale, (double) maxTexture / key.width());
            scale = Math.min(scale, (double) maxTexture / key.height());
            int width = Math.max(1, (int) Math.floor(key.width() * scale));
            int height = Math.max(1, (int) Math.floor(key.height() * scale));
            while ((long) width * height > allowedArea || width > maxTexture || height > maxTexture) {
                if (width >= height && width > 1) width--;
                else if (height > 1) height--;
                else break;
            }
            result.put(key, new AllocationSize(width, height));
            remaining -= (long) width * height;
            remainingCount--;
        }
        return result;
    }

    public record AllocationSize(int width, int height) {
    }

}
