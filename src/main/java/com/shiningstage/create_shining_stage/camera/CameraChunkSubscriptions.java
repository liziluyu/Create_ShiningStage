package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

/** Send only already-loaded chunks. No tickets, synchronous loads or changes to the player position. */
public final class CameraChunkSubscriptions {
    private static final Map<ServerPlayer, Subscription> SUBSCRIPTIONS = new IdentityHashMap<>();
    private static final int PACKETS_PER_TICK = 4;

    private static final class Subscription {
        final ServerLevel level;
        final Set<Long> sent = new HashSet<>();
        final ArrayDeque<Long> pending = new ArrayDeque<>();
        Set<Long> chunks = Set.of();

        Subscription(ServerLevel level) {
            this.level = level;
        }
    }

    private CameraChunkSubscriptions() {}

    static Set<Long> readyChunks(ServerPlayer player, Set<Long> candidates) {
        Set<Long> ready = new LinkedHashSet<>();
        var source = player.serverLevel().getChunkSource();
        for (long key : candidates) {
            if (source.getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) != null) ready.add(key);
        }
        return Collections.unmodifiableSet(ready);
    }

    /** The client must receive the new footprint before either initial packets or drops. */
    static void update(ServerPlayer player, Set<Long> next) {
        if (next.isEmpty()) {
            clearPlayer(player);
            return;
        }
        Subscription sub = SUBSCRIPTIONS.computeIfAbsent(player, p -> new Subscription(p.serverLevel()));
        boolean expanded = !sub.chunks.containsAll(next);
        for (long key : sub.chunks) {
            if (!next.contains(key) && sub.sent.remove(key)) forgetIfRemote(player, key);
        }
        sub.chunks = next;
        sub.pending.clear();
        for (long key : next) {
            // The client retains a native chunk if the player later walks out of range.
            if (isNativeTracked(player, key)) sub.sent.add(key);
            else if (!sub.sent.contains(key)) sub.pending.add(key);
        }
        CameraEntityTracking.changed(player, expanded);
    }

    static void tick(ServerPlayer player) {
        Subscription sub = SUBSCRIPTIONS.get(player);
        if (sub == null || sub.pending.isEmpty()) return;
        int attempts = Math.min(PACKETS_PER_TICK, sub.pending.size());
        boolean changed = false;
        for (int i = 0; i < attempts; i++) {
            long key = sub.pending.remove();
            if (!isNativeTracked(player, key)) {
                var chunk = sub.level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
                if (chunk == null) {
                    // A transient gap may be shorter than the five-tick footprint refresh.
                    sub.pending.add(key);
                    continue;
                }
                player.connection.send(new ClientboundLevelChunkWithLightPacket(chunk,
                    sub.level.getLightEngine(), null, null));
            }
            sub.sent.add(key);
            changed = true;
        }
        if (changed) CameraEntityTracking.packetsSent(player);
    }

    public static boolean contains(ServerPlayer player, int x, int z) {
        Subscription sub = SUBSCRIPTIONS.get(player);
        return sub != null && sub.level == player.serverLevel() && sub.sent.contains(ChunkPos.asLong(x, z));
    }

    public static boolean isDesired(ServerPlayer player, int x, int z) {
        Subscription sub = SUBSCRIPTIONS.get(player);
        return sub != null && sub.level == player.serverLevel() && sub.chunks.contains(ChunkPos.asLong(x, z));
    }

    public static boolean hasSubscription(ServerPlayer player) {
        return SUBSCRIPTIONS.containsKey(player);
    }

    public static List<ServerPlayer> viewers(ServerLevel level, int x, int z) {
        if (SUBSCRIPTIONS.isEmpty()) return List.of();
        List<ServerPlayer> viewers = new ArrayList<>();
        for (var entry : SUBSCRIPTIONS.entrySet()) {
            ServerPlayer player = entry.getKey();
            if (player.serverLevel() == level && player.isAlive() && contains(player, x, z))
                viewers.add(player);
        }
        return viewers;
    }

    public static void clearPlayer(ServerPlayer player) {
        Subscription old = SUBSCRIPTIONS.remove(player);
        if (old == null) return;
        CameraEntityTracking.clear(player);
        if (old.level == player.serverLevel() && player.isAlive() && !player.isRemoved())
            for (long key : old.sent) forgetIfRemote(player, key);
    }

    private static void forgetIfRemote(ServerPlayer player, long key) {
        if (!isNativeTracked(player, key))
            player.connection.send(new ClientboundForgetLevelChunkPacket(ChunkPos.getX(key), ChunkPos.getZ(key)));
    }

    private static boolean isNativeTracked(ServerPlayer player, long key) {
        var registry = (CameraEntityTracking.Registry) player.serverLevel().getChunkSource().chunkMap;
        var center = player.getLastSectionPos();
        return ChunkMap.isChunkInRange(ChunkPos.getX(key), ChunkPos.getZ(key), center.x(), center.z(),
            registry.createShiningStage$viewDistance());
    }
}
