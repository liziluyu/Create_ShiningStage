package com.shiningstage.create_shining_stage.camera;

import java.util.HashMap;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

/** Owns independent vanilla terrain sections for active remote camera sources. */
public final class ClientCameraTerrain {
    private static final Map<CameraSourceKey, TerrainArea> AREAS = new HashMap<>();
    @Nullable private static ClientLevel owner;

    private ClientCameraTerrain() {}

    /** Returns a source-owned grid without moving the player grid. */
    public static synchronized ViewArea area(ClientLevel level, LevelRenderer renderer, SectionRenderDispatcher dispatcher,
                                CameraSourceKey source, BlockPos camera, int rangeChunks) {
        if (owner != level) {
            release();
            owner = level;
        }
        int radius = CameraViewing.chunkRadius(rangeChunks);
        TerrainArea cached = AREAS.get(source);
        if (cached == null || cached.area().getViewDistance() != radius || cached.dispatcher() != dispatcher) {
            if (cached != null) {
                retire(cached.area());
                cached.area().releaseAllBuffers();
            }
            CameraArea created = new CameraArea(dispatcher, level, radius, renderer);
            created.repositionCamera(camera.getX(), camera.getZ());
            cached = new TerrainArea(created, dispatcher, camera.getX() >> 4, camera.getZ() >> 4);
            for (SectionRenderDispatcher.RenderSection section : created.sections) {
                RETIRED_SECTIONS.remove(section);
                SECTION_OWNERS.add(section);
            }
            AREAS.put(source, cached);
        } else if (cached.centerX() != (camera.getX() >> 4) || cached.centerZ() != (camera.getZ() >> 4)) {
            cached.area().repositionCamera(camera.getX(), camera.getZ());
            cached = new TerrainArea(cached.area(), dispatcher, camera.getX() >> 4, camera.getZ() >> 4);
            AREAS.put(source, cached);
        }
        return cached.area();
    }

    /** A renderer rebuild already released this grid while it was installed in LevelRenderer. */
    public static synchronized void forgetReleasedArea(CameraSourceKey source, ViewArea area) {
        TerrainArea cached = AREAS.get(source);
        if (cached != null && cached.area() == area) {
            AREAS.remove(source);
            retire(area);
        }
    }

    /** Releases view areas whose source is no longer selected for remote viewing. */
    public static synchronized void retainSources(Collection<CameraSourceKey> sources) {
        if (AREAS.isEmpty()) return;
        var iterator = AREAS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (sources.contains(entry.getKey())) continue;
            retire(entry.getValue().area());
            entry.getValue().area().releaseAllBuffers();
            iterator.remove();
        }
    }

    /** Clear stale meshes on unload even when light is no longer available for a rebuild. */
    public static synchronized void chunkRemoved(ClientLevel level, ChunkPos chunk) {
        if (owner != level) return;
        for (TerrainArea cached : AREAS.values()) {
            if (cached.covers(chunk.x, chunk.z)) cached.area().forget(level, chunk);
        }
    }

    public static synchronized void chunkChanged(ChunkPos chunk) {
        ClientLevel level = owner;
        if (level == null) return;
        for (TerrainArea cached : AREAS.values()) {
            ViewArea area = cached.area();
            if (!cached.covers(chunk.x, chunk.z)) continue;
            for (int y = level.getMinSection(); y < level.getMaxSection(); y++) {
                area.setDirty(chunk.x, y, chunk.z, false);
            }
        }
    }

    public static synchronized void sectionChanged(int x, int y, int z, boolean important) {
        if (owner == null || y < owner.getMinSection() || y >= owner.getMaxSection()) return;
        for (TerrainArea cached : AREAS.values()) {
            if (cached.covers(x, z)) cached.area().setDirty(x, y, z, important);
        }
    }

    public static synchronized boolean isRemoteSection(SectionRenderDispatcher.RenderSection section) {
        return SECTION_OWNERS.contains(section) || RETIRED_SECTIONS.contains(section);
    }

    public static synchronized void release() {
        AREAS.values().forEach(cached -> retire(cached.area()));
        AREAS.values().forEach(cached -> cached.area().releaseAllBuffers());
        AREAS.clear();
        owner = null;
    }

    private static void retire(ViewArea area) {
        for (SectionRenderDispatcher.RenderSection section : area.sections) {
            SECTION_OWNERS.remove(section);
            RETIRED_SECTIONS.add(section);
        }
    }

    private record TerrainArea(CameraArea area, SectionRenderDispatcher dispatcher, int centerX, int centerZ) {
        boolean covers(int x, int z) {
            return Math.abs(x - centerX) <= area.getViewDistance() && Math.abs(z - centerZ) <= area.getViewDistance();
        }
    }

    private static final class CameraArea extends ViewArea {
        CameraArea(SectionRenderDispatcher dispatcher, ClientLevel level, int radius, LevelRenderer renderer) {
            super(dispatcher, level, radius, renderer);
        }

        void forget(ClientLevel level, ChunkPos chunk) {
            for (int y = level.getMinSection(); y < level.getMaxSection(); y++) {
                BlockPos origin = new BlockPos(chunk.getMinBlockX(), y << 4, chunk.getMinBlockZ());
                var section = getRenderSectionAt(origin);
                if (section != null && section.getOrigin().equals(origin))
                    section.setOrigin(origin.getX(), origin.getY(), origin.getZ());
            }
        }
    }

    private static final Set<SectionRenderDispatcher.RenderSection> SECTION_OWNERS =
        Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final Set<SectionRenderDispatcher.RenderSection> RETIRED_SECTIONS =
        Collections.newSetFromMap(new WeakHashMap<>());
}
