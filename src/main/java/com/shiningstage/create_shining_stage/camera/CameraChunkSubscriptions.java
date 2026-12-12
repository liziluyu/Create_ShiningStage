package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import com.shiningstage.create_shining_stage.mixin.camera.PlayerChunkSenderAccessor;

/** Sends already-loaded chunks around a camera to a player without acquiring chunk tickets. */
public final class CameraChunkSubscriptions {
    private record Subscription(ResourceKey<Level> dimension, Set<Long> chunks) {}

    private static final Map<ServerPlayer, Subscription> SUBSCRIPTIONS = new IdentityHashMap<>();

    private CameraChunkSubscriptions() {}

    /**
     * Replaces this player's remote chunk set. Keys are packed ChunkPos values and must describe
     * already-loaded chunks in the player's current dimension. Chunks absent from the loaded FULL
     * set are ignored, so this method never requests loading or generation.
     */
    public static void update(ServerPlayer player, Set<Long> desired) {
        if (player == null || player.isRemoved()) return;

        Subscription oldSubscription = SUBSCRIPTIONS.get(player);
        if (oldSubscription != null && !oldSubscription.dimension().equals(player.serverLevel().dimension())) {
            clearPlayer(player);
            oldSubscription = null;
        }
        Set<Long> previous = oldSubscription != null && oldSubscription.dimension().equals(player.serverLevel().dimension())
                ? oldSubscription.chunks()
                : Set.of();
        Set<Long> next = new java.util.HashSet<>();

        for (long key : desired) {
            LevelChunk loaded = loadedFullChunk(player, key);
            if (loaded != null) next.add(key);
        }

        for (long oldKey : previous) {
            if (!next.contains(oldKey) && !isNativeTracked(player, oldKey)) {
                player.connection.chunkSender.dropChunk(player, new ChunkPos(oldKey));
            }
        }

        for (long key : next) {
            if (!previous.contains(key) && !isNativeTracked(player, key)
                    && !player.connection.chunkSender.isPending(key)) {
                LevelChunk loaded = loadedFullChunk(player, key);
                if (loaded != null) player.connection.chunkSender.markChunkPendingToSend(loaded);
            }
        }

        if (next.isEmpty()) SUBSCRIPTIONS.remove(player);
        else SUBSCRIPTIONS.put(player, new Subscription(player.serverLevel().dimension(), next));
    }

    /** True once a remote chunk's initial packet has left the pending sender queue. */
    public static boolean contains(ServerPlayer player, int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        Subscription subscription = SUBSCRIPTIONS.get(player);
        return subscription != null && subscription.dimension().equals(player.serverLevel().dimension())
                && subscription.chunks().contains(key) && player.isAlive()
                && !player.connection.chunkSender.isPending(key);
    }

    /** True for desired remote membership, including a pending initial packet. */
    public static boolean isDesired(ServerPlayer player, int chunkX, int chunkZ) {
        Subscription subscription = SUBSCRIPTIONS.get(player);
        return subscription != null && subscription.dimension().equals(player.serverLevel().dimension())
                && subscription.chunks().contains(ChunkPos.asLong(chunkX, chunkZ));
    }

    /** Used by ChunkMap's vanilla sender when its TICKING-only lookup misses an already FULL chunk. */
    public static boolean hasDesiredChunk(ServerLevel level, long key) {
        for (Map.Entry<ServerPlayer, Subscription> entry : SUBSCRIPTIONS.entrySet()) {
            if (entry.getKey().serverLevel() == level && entry.getValue().dimension().equals(level.dimension())
                && entry.getValue().chunks().contains(key)) return true;
        }
        return false;
    }

    /** Returns only remote viewers whose chunk packet has left the pending sender queue. */
    public static List<ServerPlayer> viewers(ServerLevel level, int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        if (SUBSCRIPTIONS.isEmpty()) return List.of();
        List<ServerPlayer> viewers = new ArrayList<>();
        for (Map.Entry<ServerPlayer, Subscription> entry : SUBSCRIPTIONS.entrySet()) {
            ServerPlayer player = entry.getKey();
            if (player.serverLevel() == level && entry.getValue().dimension().equals(level.dimension())
                    && entry.getValue().chunks().contains(key) && player.isAlive()
                    && !player.connection.chunkSender.isPending(key)) {
                viewers.add(player);
            }
        }
        return viewers.isEmpty() ? List.of() : Collections.unmodifiableList(viewers);
    }

    /** Called when the player logs out, changes dimension, or is replaced by a respawned player. */
    public static void clearPlayer(ServerPlayer player) {
        Subscription removed = SUBSCRIPTIONS.remove(player);
        if (removed == null) return;
        for (long key : removed.chunks()) {
            if (isNativeTracked(player, key)) continue;
            if (removed.dimension().equals(player.serverLevel().dimension()) && player.isAlive())
                player.connection.chunkSender.dropChunk(player, new ChunkPos(key));
            else ((PlayerChunkSenderAccessor) player.connection.chunkSender).createShiningStage$getPendingChunks().remove(key);
        }
    }

    private static boolean isNativeTracked(ServerPlayer player, long key) {
        ChunkPos pos = new ChunkPos(key);
        return player.getChunkTrackingView().contains(pos.x, pos.z);
    }

    /** Returns only a FULL chunk already present in the server's loaded map. */
    static LevelChunk loadedFullChunk(ServerPlayer player, long key) {
        ChunkPos pos = new ChunkPos(key);
        return player.serverLevel().getChunkSource().getChunkNow(pos.x, pos.z);
    }
}
