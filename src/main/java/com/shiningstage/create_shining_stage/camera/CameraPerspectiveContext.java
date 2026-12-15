package com.shiningstage.create_shining_stage.camera;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The active off-screen camera while a Veil perspective is rendering the world. */
public final class CameraPerspectiveContext {
    private static final ThreadLocal<Snapshot> CURRENT = new ThreadLocal<>();

    private CameraPerspectiveContext() {
    }

    public static Scope open(int rangeChunks, CameraSourceKey source, Vec3 position) {
        Snapshot previous = CURRENT.get();
        CURRENT.set(new Snapshot(rangeChunks, source, position, null));
        return new Scope(previous);
    }

    /** Attach the actual camera passed by LevelRenderer during the active Veil pass. */
    public static void attachCamera(Camera camera) {
        Snapshot current = CURRENT.get();
        if (current != null) CURRENT.set(new Snapshot(current.rangeChunks(), current.source(), current.position(), camera));
    }

    @Nullable
    public static Snapshot current() {
        return CURRENT.get();
    }

    @Nullable
    public static Camera currentCamera() {
        Snapshot current = CURRENT.get();
        return current == null ? null : current.camera();
    }

    public record Snapshot(int rangeChunks, CameraSourceKey source, Vec3 position, @Nullable Camera camera) {
    }

    public static final class Scope implements AutoCloseable {
        @Nullable
        private final Snapshot previous;
        private boolean closed;

        private Scope(@Nullable Snapshot previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }
}
