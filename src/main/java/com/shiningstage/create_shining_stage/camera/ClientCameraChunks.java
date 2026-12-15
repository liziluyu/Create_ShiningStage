package com.shiningstage.create_shining_stage.camera;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.Set;
import com.shiningstage.create_shining_stage.compat.sodium.SodiumRemoteChunkCompat;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.jetbrains.annotations.Nullable;

/** Retains camera-view chunks alongside the player's vanilla chunk cache. */
public final class ClientCameraChunks {
    private static volatile Set<Long> desired = Set.of();
    private static final Map<Long, LevelChunk> REMOTE = new ConcurrentHashMap<>();
    @Nullable private static volatile ClientLevel owner;

    private ClientCameraChunks() {}

    /** Replaces the camera footprint. Called before the corresponding full chunk packets arrive. */
    public static void update(Set<Long> chunkKeys) {
        ClientLevel current = net.minecraft.client.Minecraft.getInstance().level;
        if (owner != current) {
            releaseAll();
            owner = current;
        }
        Set<Long> next = Set.copyOf(chunkKeys);
        for (long key : Set.copyOf(REMOTE.keySet())) {
            if (!next.contains(key)) release(key, REMOTE.get(key));
        }
        desired = next;
    }

    public static boolean contains(int x, int z) {
        return desired.contains(ChunkPos.asLong(x, z));
    }

    @Nullable
    public static LevelChunk get(ClientLevel level, int x, int z) {
        // Compilation workers may read an old level. Never change ownership from a lookup.
        if (level != owner) return null;
        LevelChunk chunk = REMOTE.get(ChunkPos.asLong(x, z));
        return chunk != null && chunk.getLevel() == level ? chunk : null;
    }

    /** Retain a chunk as the native ring drops or overwrites it. */
    public static void retain(LevelChunk chunk) {
        if (chunk.getLevel() != owner) return;
        long key = chunk.getPos().toLong();
        if (!desired.contains(key)) return;
        LevelChunk previous = REMOTE.get(key);
        if (previous != null && previous != chunk) previous.clearAllBlockEntities();
        REMOTE.put(key, chunk);
    }

    /** Store the freshly decoded remote chunk before vanilla load callbacks inspect the level. */
    public static void put(ClientLevel level, LevelChunk chunk) {
        bind(level);
        REMOTE.put(chunk.getPos().toLong(), chunk);
        SodiumRemoteChunkCompat.blocksReceived(level, chunk.getPos());
    }

    /** A desired chunk has moved back into the native player ring; discard any stale retained copy. */
    public static void nativeArrived(ClientLevel level, LevelChunk nativeChunk) {
        bind(level);
        long key = nativeChunk.getPos().toLong();
        LevelChunk retained = REMOTE.get(key);
        if (retained == nativeChunk) {
            REMOTE.remove(key);
        } else if (retained != null) {
            REMOTE.remove(key);
            // The native replacement is also registered by Sodium's regular packet callback.
            // Do not run a coordinate-wide unload after the new native chunk has loaded: that would
            // clear its light and renderer state. This is only a detached duplicate object now.
            retained.clearAllBlockEntities();
        }
    }

    public static boolean shouldRetainOnUnload(LevelChunk chunk) {
        return REMOTE.get(chunk.getPos().toLong()) == chunk && desired.contains(chunk.getPos().toLong());
    }

    public static void clear() {
        releaseAll();
        desired = Set.of();
        owner = null;
    }

    /** Preserve currently loaded desired chunks before the native ring is moved or resized. */
    public static void retainDesiredChunks(ClientLevel level) {
        for (long key : desired) {
            ChunkPos pos = new ChunkPos(key);
            LevelChunk chunk = level.getChunkSource().getChunk(pos.x, pos.z, ChunkStatus.FULL, false);
            if (chunk != null) retain(chunk);
        }
    }

    private static void bind(ClientLevel level) {
        if (owner != level) {
            releaseAll();
            owner = level;
        }
    }

    private static void releaseAll() {
        for (long key : Set.copyOf(REMOTE.keySet())) release(key, REMOTE.get(key));
        REMOTE.clear();
    }

    private static void release(long key, @Nullable LevelChunk chunk) {
        if (chunk == null || REMOTE.get(key) != chunk) return;
        REMOTE.remove(key);
        if (owner == null || isNative(owner, chunk)) return;
        ClientLevel releasingLevel = owner;
        SodiumRemoteChunkCompat.blocksReleased(releasingLevel, chunk.getPos());
        NeoForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));
        releasingLevel.unload(chunk);
        releasingLevel.queueLightUpdate(() -> {
            if (releasingLevel.getChunkSource().getChunkNow(chunk.getPos().x, chunk.getPos().z) != null) return;
            var engine = releasingLevel.getChunkSource().getLightEngine();
            ChunkPos pos = chunk.getPos();
            engine.setLightEnabled(pos, false);
            for (int section = engine.getMinLightSection(); section < engine.getMaxLightSection(); section++) {
                var sectionPos = net.minecraft.core.SectionPos.of(pos, section);
                engine.queueSectionData(net.minecraft.world.level.LightLayer.BLOCK, sectionPos, null);
                engine.queueSectionData(net.minecraft.world.level.LightLayer.SKY, sectionPos, null);
            }
            for (int section = releasingLevel.getMinSection(); section < releasingLevel.getMaxSection(); section++) {
                engine.updateSectionStatus(net.minecraft.core.SectionPos.of(pos, section), true);
            }
        });
    }

    private static boolean isNative(ClientLevel level, LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        return level.getChunkSource().getChunk(pos.x, pos.z, ChunkStatus.FULL, false) == chunk;
    }
}
