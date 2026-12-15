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

    /** Respect vanilla ticking and send dependencies without requesting any chunk tickets. */
    static Set<Long> readyChunks(ServerPlayer player, Set<Long> candidates) {
        var chunkMap = player.serverLevel().getChunkSource().chunkMap;
        Set<Long> ready = new java.util.HashSet<>();
        for (long key : candidates) {
            if (chunkMap.getChunkToSend(key) != null) ready.add(key);
        }
        return Set.copyOf(ready);
    }

    /** The client must receive the new footprint before either initial packets or drops. */
    static void update(ServerPlayer player, Set<Long> next) {
        if (player.isRemoved()) return;

        Subscription oldSubscription = SUBSCRIPTIONS.get(player);
        if (oldSubscription != null && !oldSubscription.dimension().equals(player.serverLevel().dimension())) {
            clearPlayer(player);
            oldSubscription = null;
        }
        Set<Long> previous = oldSubscription == null ? Set.of() : oldSubscription.chunks();
        for (long key : next) {
            if (!previous.contains(key) && !isNativeTracked(player, key)
                    && !player.connection.chunkSender.isPending(key)) {
                LevelChunk ready = player.serverLevel().getChunkSource().chunkMap.getChunkToSend(key);
                if (ready != null) player.connection.chunkSender.markChunkPendingToSend(ready);
            }
        }

        if (next.isEmpty()) SUBSCRIPTIONS.remove(player);
        else SUBSCRIPTIONS.put(player, new Subscription(player.serverLevel().dimension(), next));
        CameraEntityTracking.changed(player, !previous.containsAll(next));
        for (long oldKey : previous) {
            if (!next.contains(oldKey) && !isNativeTracked(player, oldKey)) {
                player.connection.chunkSender.dropChunk(player, new ChunkPos(oldKey));
            }
        }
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

    public static boolean hasSubscription(ServerPlayer player) {
        Subscription subscription = SUBSCRIPTIONS.get(player);
        return subscription != null && subscription.dimension().equals(player.serverLevel().dimension());
    }

    /** Chunks whose initial packet has left the sender's pending queue. */
    public static Set<Long> sentChunks(ServerPlayer player) {
        Subscription subscription = SUBSCRIPTIONS.get(player);
        if (subscription == null || !subscription.dimension().equals(player.serverLevel().dimension())) return Set.of();
        Set<Long> sent = new java.util.HashSet<>();
        for (long key : subscription.chunks()) if (!player.connection.chunkSender.isPending(key)) sent.add(key);
        return Set.copyOf(sent);
    }

    public static boolean sentStateChanged(ServerPlayer player, Set<Long> previous) {
        Subscription subscription = SUBSCRIPTIONS.get(player);
        if (subscription == null || !subscription.dimension().equals(player.serverLevel().dimension())) return !previous.isEmpty();
        for (long key : subscription.chunks()) {
            if (previous.contains(key) == player.connection.chunkSender.isPending(key)) return true;
        }
        // Membership changes already replace the sent snapshot in CameraViewing.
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
        CameraEntityTracking.clear(player);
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
}
