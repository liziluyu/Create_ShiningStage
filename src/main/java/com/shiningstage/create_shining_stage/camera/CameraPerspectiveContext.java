package com.shiningstage.create_shining_stage.camera;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The active off-screen camera while a Veil perspective is rendering the world. */
public final class CameraPerspectiveContext {
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private CameraPerspectiveContext() {
    }

    public static Scope open(int rangeChunks, CameraSourceKey source, Vec3 position) {
        Scope scope = new Scope(CURRENT.get(), new Snapshot(rangeChunks, source, position, null));
        CURRENT.set(scope);
        return scope;
    }

    /** Attach the actual camera passed by LevelRenderer during the active Veil pass. */
    public static void attachCamera(Camera camera) {
        Scope scope = CURRENT.get();
        if (scope == null) return;
        Snapshot view = scope.view;
        scope.view = new Snapshot(view.rangeChunks(), view.source(), view.position(), camera);
    }

    /** Let the renderer finish its own cleanup before reporting an internally handled failure. */
    public static void reportFailure(String message) {
        Scope scope = CURRENT.get();
        if (scope != null && scope.failure == null) scope.failure = new IllegalStateException(message);
    }

    @Nullable
    public static Snapshot current() {
        Scope scope = CURRENT.get();
        return scope == null ? null : scope.view;
    }

    @Nullable
    public static Camera currentCamera() {
        Snapshot current = current();
        return current == null ? null : current.camera();
    }

    public record Snapshot(int rangeChunks, CameraSourceKey source, Vec3 position, @Nullable Camera camera) {
    }

    public static final class Scope implements AutoCloseable {
        @Nullable
        private final Scope previous;
        private Snapshot view;
        @Nullable private RuntimeException failure;
        private boolean closed;

        private Scope(@Nullable Scope previous, Snapshot view) {
            this.previous = previous;
            this.view = view;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
            if (failure != null) throw failure;
        }
    }
}
