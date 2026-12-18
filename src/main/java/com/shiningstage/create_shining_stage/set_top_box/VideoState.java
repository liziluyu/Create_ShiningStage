package com.shiningstage.create_shining_stage.set_top_box;

import java.net.URI;
import java.util.Locale;

import net.minecraft.nbt.CompoundTag;

/** Immutable server timeline. A monotonic clock with a wall-time origin survives saves and reassembly. */
public record VideoState(String url, long durationMs, long offsetMs, long anchorMs,
                         boolean playing, boolean loop, long revision) {
    static final VideoState EMPTY = new VideoState("", 0, 0, 0, false, false, 0);
    static final long MAX_DURATION = 7L * 24 * 60 * 60 * 1000;
    private static final long ORIGIN = System.currentTimeMillis() - localTime();

    static long localTime() { return System.nanoTime() / 1_000_000L; }
    static long now() { return ORIGIN + localTime(); }

    /** Keep optimistic locking intact when the current source is hidden by the server policy. */
    static VideoState empty(long revision) {
        return revision == 0 ? EMPTY : new VideoState("", 0, 0, 0, false, false, revision);
    }

    static String host(String url) {
        if (url.length() > 2048) return "";
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) return "";
            return uri.getHost().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    long position(long now) {
        if (durationMs <= 0) return 0;
        long elapsed = playing ? Math.max(0, now - anchorMs) : 0;
        return loop ? (offsetMs + elapsed) % durationMs : Math.min(durationMs, offsetMs + elapsed);
    }

    VideoState apply(VideoNetwork.Action action, String input, long value, long now) {
        if (action == VideoNetwork.Action.LOAD) {
            if (host(input).isEmpty() || value < 1 || value > MAX_DURATION) return this;
            return new VideoState(input, value, 0, now, true, loop, revision + 1);
        }
        if (durationMs <= 0) return this;
        long pos = position(now);
        boolean running = playing && pos < durationMs;
        boolean repeat = loop;
        switch (action) {
            case PAUSE -> running = false;
            case PLAY -> {
                if (pos == durationMs) pos = 0;
                running = true;
            }
            case SEEK -> pos = Math.max(0L, Math.min(value, durationMs));
            case RESTART -> { pos = 0; running = true; }
            case LOOP -> repeat = value != 0;
        }
        return new VideoState(url, durationMs, pos, now, running, repeat, revision + 1);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Url", url);
        tag.putLong("Duration", durationMs);
        tag.putLong("Offset", offsetMs);
        tag.putLong("Anchor", anchorMs);
        tag.putBoolean("Playing", playing);
        tag.putBoolean("Loop", loop);
        tag.putLong("Revision", revision);
        return tag;
    }

    static VideoState read(CompoundTag tag) {
        String url = tag.getString("Url");
        long duration = tag.getLong("Duration");
        if (url.isEmpty() && duration == 0) return empty(tag.getLong("Revision"));
        if (host(url).isEmpty() || duration < 1 || duration > MAX_DURATION) return EMPTY;
        return new VideoState(url, duration, Math.max(0L, Math.min(tag.getLong("Offset"), duration)),
            Math.max(0, tag.getLong("Anchor")), tag.getBoolean("Playing"),
            tag.getBoolean("Loop"), tag.getLong("Revision"));
    }
}
