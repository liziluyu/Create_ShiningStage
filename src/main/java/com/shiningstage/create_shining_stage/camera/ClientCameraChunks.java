package com.shiningstage.create_shining_stage.camera;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.ChunkEvent;

import org.jetbrains.annotations.Nullable;

/** Only camera packets and explicitly read previews are owned here. Never retain the player's ring. */
public final class ClientCameraChunks {
    private static final Map<Long, LevelChunk> REMOTE = new ConcurrentHashMap<>();
    private static final Set<Long> EXPECTED = new HashSet<>();
    private static final Set<Long> PREVIEWS = new HashSet<>();
    @Nullable private static volatile ClientLevel owner;

    private ClientCameraChunks() {}

    static void receive(CameraViewing.ChunkBatch batch) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !batch.dimension().equals(level.dimension())) return;
        bind(level);
        if (batch.adding()) {
            EXPECTED.addAll(batch.chunks());
        } else {
            for (long key : batch.chunks()) {
                EXPECTED.remove(key);
                // Farsight may have cached this packet since the original disk miss.
                ClientCameraPreviews.invalidateMiss(key);
                if (!PREVIEWS.contains(key)) release(key);
            }
        }
    }

    /** Vanilla's ring also contains chunks retained by Farsight. The mixin only fills null results. */
    @Nullable
    static LevelChunk lookup(ClientLevel level, long key) {
        LevelChunk chunk = level.getChunkSource().getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), ChunkStatus.FULL, false);
        return chunk instanceof EmptyLevelChunk ? null : chunk;
    }

    static boolean needsServer(ClientLevel level, long key) {
        LevelChunk chunk = lookup(level, key);
        if (chunk == null) return ClientCameraPreviews.missed(key);
        // Renew existing server copies without asking for a second full packet.
        return chunk == REMOTE.get(key) && !PREVIEWS.contains(key);
    }

    static boolean isPreview(long key) {
        return PREVIEWS.contains(key);
    }

    /** Called on the client thread just before decoding a vanilla chunk packet. */
    public static boolean takeIncoming(ClientLevel level, int x, int z) {
        return level == owner && EXPECTED.remove(ChunkPos.asLong(x, z));
    }

    @Nullable
    public static LevelChunk get(ClientLevel level, int x, int z) {
        // Compilation workers may read an old level. Never change ownership from a lookup.
        if (level != owner) return null;
        LevelChunk chunk = REMOTE.get(ChunkPos.asLong(x, z));
        return chunk != null && chunk.getLevel() == level ? chunk : null;
    }

    public static void put(ClientLevel level, LevelChunk chunk) {
        bind(level);
        long key = chunk.getPos().toLong();
        LevelChunk old = REMOTE.put(key, chunk);
        if (old != null && old != chunk) old.clearAllBlockEntities();
        PREVIEWS.remove(key);
    }

    /** Decode a cached packet through vanilla so light and block entity handling stay consistent. */
    static boolean installPreview(ClientLevel level, long key, ClientboundLevelChunkWithLightPacket packet) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null || packet.getX() != ChunkPos.getX(key) || packet.getZ() != ChunkPos.getZ(key)
            || lookup(level, key) != null || EXPECTED.contains(key)) return false;
        bind(level);
        EXPECTED.add(key);
        try {
            connection.handleLevelChunkWithLight(packet);
            if (!REMOTE.containsKey(key)) return false;
            PREVIEWS.add(key);
            return true;
        } catch (RuntimeException failure) {
            release(key);
            return false;
        } finally {
            EXPECTED.remove(key);
        }
    }

    static void retainPreviews(Set<Long> next) {
        for (long key : Set.copyOf(PREVIEWS)) {
            if (!next.contains(key)) release(key);
        }
    }

    /** A regular chunk packet takes priority. Never unload its new light or renderer state. */
    public static void nativeArrived(ClientLevel level, LevelChunk nativeChunk) {
        if (owner != level) return;
        long key = nativeChunk.getPos().toLong();
        if (REMOTE.get(key) == nativeChunk) return;
        ClientCameraPreviews.invalidateMiss(key);
        LevelChunk old = REMOTE.remove(key);
        PREVIEWS.remove(key);
        if (old != null) old.clearAllBlockEntities();
    }

    public static void clear() {
        EXPECTED.clear();
        for (long key : Set.copyOf(REMOTE.keySet())) release(key);
        PREVIEWS.clear();
        owner = null;
    }

    private static void bind(ClientLevel level) {
        if (owner != level) {
            clear();
            owner = level;
        }
    }

    private static void release(long key) {
        PREVIEWS.remove(key);
        LevelChunk chunk = REMOTE.remove(key);
        if (chunk == null || owner == null) return;
        ClientLevel releasingLevel = owner;
        if (lookup(releasingLevel, key) != null) {
            chunk.clearAllBlockEntities();
            return;
        }
        MinecraftForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));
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
}
