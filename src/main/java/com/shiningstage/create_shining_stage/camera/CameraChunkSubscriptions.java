package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.shiningstage.create_shining_stage.registry.StageNetwork;

import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.network.PacketDistributor;

/** Server-thread scheduling for already-loaded chunks. Never add tickets or move the player. */
public final class CameraChunkSubscriptions {
    private static final int PER_PLAYER_LIMIT = 4;
    private static final int RETRY_TICKS = 40;
    private static final Map<ServerPlayer, Subscription> SUBSCRIPTIONS = new IdentityHashMap<>();
    private static final ArrayDeque<ServerPlayer> ROTATION = new ArrayDeque<>();

    private static final class Subscription {
        final ServerLevel level;
        final Set<Long> sent = new HashSet<>();
        final Set<Long> dropped = new HashSet<>();
        final Set<Long> pending = new LinkedHashSet<>();
        final Map<Long, Integer> retryAt = new HashMap<>();
        Set<Long> chunks = Set.of();

        Subscription(ServerLevel level) {
            this.level = level;
        }
    }

    private CameraChunkSubscriptions() {}

    static void update(ServerPlayer player, Set<Long> next, int tick) {
        if (!next.isEmpty()) next.removeIf(key -> isNativeTracked(player, key));
        if (next.isEmpty()) {
            clearPlayer(player);
            return;
        }
        Subscription sub = SUBSCRIPTIONS.computeIfAbsent(player, p -> {
            ROTATION.addLast(p);
            return new Subscription(p.serverLevel());
        });
        boolean changed = !next.equals(sub.chunks);
        boolean expanded = changed && !sub.chunks.containsAll(next);
        if (changed) {
            for (long key : sub.chunks) {
                if (!next.contains(key) && sub.sent.remove(key)) sub.dropped.add(key);
            }
            sub.retryAt.keySet().retainAll(next);
            sub.chunks = next;
        }
        // Expired misses go behind untried work. Renewals must not reset either queue.
        sub.pending.removeIf(key -> !next.contains(key));
        for (long key : next) {
            if (sub.sent.contains(key)) continue;
            Integer retry = sub.retryAt.get(key);
            if (retry != null && tick - retry < 0) continue;
            sub.retryAt.remove(key);
            sub.pending.add(key);
        }
        if (changed) CameraEntityTracking.changed(player, expanded);
    }

    /** The next tick starts with the player after the last slot, even if the budget was one. */
    static void tick(int tick, int budget) {
        if (ROTATION.isEmpty()) return;
        Map<ServerLevel, Map<Long, ClientboundLevelChunkWithLightPacket>> packets = new IdentityHashMap<>();
        Map<ServerPlayer, Map<Long, ClientboundLevelChunkWithLightPacket>> batches = new IdentityHashMap<>();
        for (int round = 0; round < PER_PLAYER_LIMIT && budget > 0; round++) {
            int before = budget;
            for (int i = ROTATION.size(); i > 0 && budget > 0; i--) {
                ServerPlayer player = ROTATION.removeFirst();
                ROTATION.addLast(player);
                Subscription sub = SUBSCRIPTIONS.get(player);
                if (sub.pending.isEmpty()) continue;
                var pending = sub.pending.iterator();
                long key = pending.next();
                pending.remove();
                if (isNativeTracked(player, key)) continue;
                budget--;
                // Reuse the same tick's chunk/light snapshot (or miss), but charge every recipient.
                var world = packets.computeIfAbsent(sub.level, ignored -> new HashMap<>());
                if (!world.containsKey(key)) {
                    var chunk = sub.level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
                    world.put(key, chunk == null ? null : new ClientboundLevelChunkWithLightPacket(
                        chunk, sub.level.getLightEngine(), null, null));
                }
                var packet = world.get(key);
                if (packet == null) {
                    sub.retryAt.put(key, tick + RETRY_TICKS);
                    continue;
                }
                batches.computeIfAbsent(player, ignored -> new LinkedHashMap<>()).put(key, packet);
            }
            if (before == budget) break;
        }
        for (ServerPlayer player : ROTATION) {
            Subscription sub = SUBSCRIPTIONS.get(player);
            boolean dropped = !sub.dropped.isEmpty();
            if (dropped) {
                sendBatch(player, false, sub.dropped);
                sub.dropped.clear();
            }
            var batch = batches.get(player);
            if (batch != null) {
                sendBatch(player, true, batch.keySet());
                batch.values().forEach(packet -> player.connection.send(packet));
                sub.sent.addAll(batch.keySet());
            }
            if (dropped || batch != null) CameraEntityTracking.packetsSent(player);
        }
    }

    /** Stop deltas immediately. Batch the client releases at the end of the tick. */
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || SUBSCRIPTIONS.isEmpty()) return;
        long key = event.getChunk().getPos().toLong();
        for (Subscription sub : SUBSCRIPTIONS.values()) {
            if (sub.level != level || !sub.sent.remove(key)) continue;
            sub.dropped.add(key);
            sub.retryAt.put(key, level.getServer().getTickCount() + RETRY_TICKS);
        }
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
        for (ServerPlayer player : SUBSCRIPTIONS.keySet()) {
            if (player.serverLevel() == level && player.isAlive() && contains(player, x, z))
                viewers.add(player);
        }
        return viewers;
    }

    public static void clearPlayer(ServerPlayer player) {
        Subscription old = SUBSCRIPTIONS.remove(player);
        if (old == null) return;
        ROTATION.remove(player);
        CameraEntityTracking.clear(player);
        old.dropped.addAll(old.sent);
        if (old.level == player.serverLevel() && !old.dropped.isEmpty() && !player.isRemoved())
            sendBatch(player, false, old.dropped);
    }

    private static void sendBatch(ServerPlayer player, boolean adding, Set<Long> keys) {
        StageNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
            new CameraViewing.ChunkBatch(player.serverLevel().dimension(), adding, List.copyOf(keys)));
    }

    private static boolean isNativeTracked(ServerPlayer player, long key) {
        var registry = (CameraEntityTracking.Registry) player.serverLevel().getChunkSource().chunkMap;
        var center = player.getLastSectionPos();
        return ChunkMap.isChunkInRange(ChunkPos.getX(key), ChunkPos.getZ(key), center.x(), center.z(),
            registry.createShiningStage$viewDistance());
    }
}
