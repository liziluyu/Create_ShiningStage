package com.shiningstage.create_shining_stage.monitor;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.registry.ModBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;

/** Retries monitor wall topology when a chunk edge becomes readable or unreadable. */
public final class MonitorTopologyLifecycle {
    private static final Map<ServerLevel, Pending> LEVELS = new WeakHashMap<>();

    private MonitorTopologyLifecycle() {}

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk)) return;
        synchronized (LEVELS) {
            Pending pending = LEVELS.computeIfAbsent(level, ignored -> new Pending());
            long key = chunkKey(event.getChunk().getPos().x, event.getChunk().getPos().z);
            pending.retryLoads.add(key);
            addCardinalNeighbors(pending.refreshLoaded, event.getChunk().getPos().x, event.getChunk().getPos().z);
        }
    }

    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        synchronized (LEVELS) {
            Pending pending = LEVELS.computeIfAbsent(level, ignored -> new Pending());
            int x = event.getChunk().getPos().x;
            int z = event.getChunk().getPos().z;
            pending.retryLoads.remove(chunkKey(x, z));
            addCardinalNeighbors(pending.refreshLoaded, x, z);
        }
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        Pending pending;
        synchronized (LEVELS) {
            pending = LEVELS.get(level);
        }
        if (pending == null) return;

        Set<Long> refresh = new HashSet<>();
        synchronized (LEVELS) {
            var loads = pending.retryLoads.iterator();
            while (loads.hasNext()) {
                long key = loads.next();
                int x = (int) (key >> 32);
                int z = (int) key;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                // ChunkEvent.Load may precede FULL promotion. Keep the notification and retry next tick.
                if (chunk == null) continue;
                refresh.add(key);
                addCardinalNeighbors(refresh, x, z);
                loads.remove();
            }
            refresh.addAll(pending.refreshLoaded);
            pending.refreshLoaded.clear();
        }

        for (long key : refresh) {
            int x = (int) (key >> 32);
            int z = (int) key;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
            if (chunk == null) continue; // Never request an unloaded chunk.
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity instanceof MonitorBlockEntity
                    && level.getBlockState(blockEntity.getBlockPos()).is(ModBlocks.MONITOR.get()))
                    enqueue(level, blockEntity.getBlockPos());
            }
        }
        Set<BlockPos> positions;
        synchronized (LEVELS) {
            positions = new HashSet<>(pending.positions);
            pending.positions.clear();
        }
        MonitorWall.refreshBatch(level, positions);
    }

    static void enqueue(ServerLevel level, BlockPos pos) {
        synchronized (LEVELS) {
            LEVELS.computeIfAbsent(level, ignored -> new Pending()).positions.add(pos.immutable());
        }
    }

    private static void addCardinalNeighbors(Set<Long> chunks, int x, int z) {
        chunks.add(chunkKey(x + 1, z));
        chunks.add(chunkKey(x - 1, z));
        chunks.add(chunkKey(x, z + 1));
        chunks.add(chunkKey(x, z - 1));
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static final class Pending {
        final Set<Long> retryLoads = new HashSet<>();
        final Set<Long> refreshLoaded = new HashSet<>();
        final Set<BlockPos> positions = new HashSet<>();
    }
}
