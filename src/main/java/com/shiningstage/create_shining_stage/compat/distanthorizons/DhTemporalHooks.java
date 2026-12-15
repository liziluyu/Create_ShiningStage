package com.shiningstage.create_shining_stage.compat.distanthorizons;

import com.mojang.logging.LogUtils;

/** Both DH targets are transformed lazily. Never disable only one half of temporal AA. */
public final class DhTemporalHooks {
    private static volatile boolean jitter;
    private static volatile boolean history;

    private DhTemporalHooks() {}

    public static void record(boolean jitterTarget, boolean complete) {
        if (jitterTarget) jitter = complete;
        else history = complete;
        if (!complete) LogUtils.getLogger().warn(
            "DH camera temporal isolation disabled, incomplete {} hooks", jitterTarget ? "jitter" : "history");
    }

    public static boolean ready() {
        return jitter && history;
    }
}
