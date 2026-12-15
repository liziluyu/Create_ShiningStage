package com.shiningstage.create_shining_stage.compat.sodium;

import foundry.veil.api.compat.SodiumCompat;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Isolates Sodium's per-view task and collector state during a Veil camera render. */
public final class SodiumCameraRenderState implements AutoCloseable {
    private static final String SODIUM_RENDERER = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer";
    private static final String MANAGER_FIELD = "renderSectionManager";
    private static final String REGIONS_FIELD = "regions";

    private static volatile ReflectionAccess reflectionAccess;

    /** Returns whether the main-view terrain renderer has finished adopting the current view distance. */
    public static boolean isTerrainReady(Minecraft minecraft) {
        int effectiveDistance = minecraft.options.getEffectiveRenderDistance();
        if (!SodiumCompat.isLoaded()) {
            return minecraft.levelRenderer.getLastViewDistance() == effectiveDistance;
        }

        // Sodium replaces vanilla setupRender and tracks its own rebuild distance.
        try {
            ReflectionAccess access = reflectionAccess();
            Object renderer = access.instanceNullable.invoke(null);
            if (renderer == null) return false;
            Object manager = access.renderSectionManager.get(renderer);
            return manager != null && access.renderDistance.getInt(renderer) == effectiveDistance;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to check Sodium terrain readiness", exception);
        }
    }

    private final Object manager;
    private final Object originalTaskLists;
    private final Object originalSectionCollector;
    private final Object originalLastSectionCollector;
    private boolean closed;

    private SodiumCameraRenderState(Object manager, Object originalTaskLists,
                                    Object originalSectionCollector, Object originalLastSectionCollector) {
        this.manager = manager;
        this.originalTaskLists = originalTaskLists;
        this.originalSectionCollector = originalSectionCollector;
        this.originalLastSectionCollector = originalLastSectionCollector;
    }

    /** Captures and isolates Sodium state, or returns a no-op snapshot when Sodium is absent. */
    public static SodiumCameraRenderState capture() {
        if (!SodiumCompat.isLoaded()) {
            return new SodiumCameraRenderState(null, null, null, null);
        }

        try {
            ReflectionAccess access = reflectionAccess();
            Object renderer = access.instanceNullable.invoke(null);
            if (renderer == null) {
                throw new IllegalStateException("Sodium renderer is unavailable during camera rendering");
            }
            Object manager = access.renderSectionManager.get(renderer);
            if (manager == null) {
                throw new IllegalStateException("Sodium render section manager is unavailable");
            }

            // Draw batches are cached on shared RenderRegion instances, independently of the
            // per-view ChunkRenderList state. Invalidate them at both view boundaries.
            access.clearLoadedRegionBatches(manager);

            // Veil 4.3.2 calls resetRenderLists before replacing taskLists. That method clears the
            // current queues, so give the perspective its own empty queues before it runs.
            Object originalTaskLists = SodiumCompat.INSTANCE.getTaskLists();
            if (!(originalTaskLists instanceof Map<?, ?> taskMap)) {
                throw new IllegalStateException("Sodium task lists are unavailable");
            }
            Object originalSectionCollector = access.sectionCollector.get(manager);
            Object originalLastSectionCollector = access.lastSectionCollector.get(manager);
            boolean originalNeedsGraphUpdate = access.needsGraphUpdate.getBoolean(manager);
            Map<Object, ArrayDeque<Object>> isolatedTaskLists = new HashMap<>();
            for (Object key : taskMap.keySet()) {
                isolatedTaskLists.put(key, new ArrayDeque<>());
            }

            SodiumCameraRenderState snapshot = new SodiumCameraRenderState(manager, originalTaskLists,
                originalSectionCollector, originalLastSectionCollector);
            boolean taskListsChanged = false;
            try {
                taskListsChanged = true;
                SodiumCompat.INSTANCE.setTaskList(isolatedTaskLists);
                access.sectionCollector.set(manager, null);
                access.lastSectionCollector.set(manager, null);
                // Force a fresh collector for this pass, even when the preceding main view did not
                // request a graph update (for example, for two feeds with identical projections).
                access.needsGraphUpdate.setBoolean(manager, true);
                return snapshot;
            } catch (ReflectiveOperationException | RuntimeException exception) {
                try {
                    access.sectionCollector.set(manager, originalSectionCollector);
                    access.lastSectionCollector.set(manager, originalLastSectionCollector);
                    access.needsGraphUpdate.setBoolean(manager, originalNeedsGraphUpdate);
                } finally {
                    if (taskListsChanged) {
                        SodiumCompat.INSTANCE.setTaskList(originalTaskLists);
                    }
                }
                throw exception;
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (exception instanceof IllegalStateException stateException) {
                throw stateException;
            }
            throw new IllegalStateException("Unable to isolate Sodium state for camera rendering", exception);
        }
    }

    @Override
    public void close() {
        if (this.closed) return;
        this.closed = true;
        if (this.manager == null) return;
        ReflectionAccess access;
        try {
            access = reflectionAccess();
            Object currentRenderer = access.instanceNullable.invoke(null);
            Object currentManager = currentRenderer == null ? null : access.renderSectionManager.get(currentRenderer);
            if (currentManager != this.manager) {
                throw new IllegalStateException(
                    "Sodium render section manager changed during camera rendering; refusing to restore stale state");
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to verify Sodium manager before restoring camera state", exception);
        }

        RuntimeException failure = null;
        try {
            access.sectionCollector.set(this.manager, this.originalSectionCollector);
            access.lastSectionCollector.set(this.manager, this.originalLastSectionCollector);
            // Recompute only the next visible-section list; keep already-built meshes intact.
            access.needsGraphUpdate.setBoolean(this.manager, true);
        } catch (ReflectiveOperationException exception) {
            failure = new IllegalStateException("Unable to restore Sodium collector state", exception);
        } catch (RuntimeException exception) {
            failure = exception;
        } finally {
            try {
                SodiumCompat.INSTANCE.setTaskList(this.originalTaskLists);
            } catch (RuntimeException exception) {
                failure = appendFailure(failure, "Unable to restore Sodium task queues", exception);
            } finally {
                try {
                    reflectionAccess().clearLoadedRegionBatches(this.manager);
                } catch (ReflectiveOperationException exception) {
                    failure = appendFailure(failure, "Unable to invalidate Sodium region batches", exception);
                } catch (RuntimeException exception) {
                    failure = appendFailure(failure, "Unable to invalidate Sodium region batches", exception);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static RuntimeException appendFailure(RuntimeException failure, String message, Exception cause) {
        if (failure == null) {
            return new IllegalStateException(message, cause);
        }
        failure.addSuppressed(new IllegalStateException(message, cause));
        return failure;
    }

    private static ReflectionAccess reflectionAccess() {
        ReflectionAccess access = reflectionAccess;
        if (access != null) {
            return access;
        }
        synchronized (SodiumCameraRenderState.class) {
            access = reflectionAccess;
            if (access == null) {
                try {
                    Class<?> rendererClass = Class.forName(SODIUM_RENDERER);
                    Method instanceNullable = rendererClass.getMethod("instanceNullable");
                    Field renderSectionManager = declaredField(rendererClass, MANAGER_FIELD);
                    Field renderDistance = declaredField(rendererClass, "renderDistance");
                    Class<?> managerClass = renderSectionManager.getType();
                    Field regions = declaredField(managerClass, REGIONS_FIELD);
                    Class<?> regionsClass = regions.getType();
                    Method getLoadedRegions = regionsClass.getMethod("getLoadedRegions");
                    Class<?> renderRegionClass = Class.forName(
                        "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion");
                    access = new ReflectionAccess(instanceNullable, renderSectionManager, renderDistance,
                        declaredField(managerClass, "sectionCollector"),
                        declaredField(managerClass, "lastSectionCollector"),
                        declaredField(managerClass, "needsGraphUpdate"), regions, getLoadedRegions,
                        renderRegionClass.getMethod("clearAllCachedBatches"));
                    reflectionAccess = access;
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException("Unable to access Sodium 0.8.13 camera render state", exception);
                }
            }
        }
        return access;
    }

    private static Field declaredField(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private record ReflectionAccess(Method instanceNullable, Field renderSectionManager, Field renderDistance,
                                    Field sectionCollector, Field lastSectionCollector,
                                    Field needsGraphUpdate, Field regions, Method getLoadedRegions,
                                    Method clearAllCachedBatches) {
        private void clearLoadedRegionBatches(Object manager) throws ReflectiveOperationException {
            Object loadedRegions = this.getLoadedRegions.invoke(this.regions.get(manager));
            if (!(loadedRegions instanceof Iterable<?> iterable)) {
                throw new IllegalStateException("Sodium loaded regions are unavailable");
            }
            for (Object region : iterable) {
                this.clearAllCachedBatches.invoke(region);
            }
        }
    }
}
