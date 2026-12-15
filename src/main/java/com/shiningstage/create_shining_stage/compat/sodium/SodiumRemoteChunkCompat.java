package com.shiningstage.create_shining_stage.compat.sodium;

import com.mojang.logging.LogUtils;
import foundry.veil.api.compat.SodiumCompat;
import java.lang.reflect.Method;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;

/** Publishes block-data readiness for chunks received outside Sodium's vanilla packet callback. */
public final class SodiumRemoteChunkCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BLOCK_DATA_READY = 1; // Sodium 0.8.x ChunkTracker status bit.
    private static volatile Access access;
    private static volatile boolean reportedFailure;

    private SodiumRemoteChunkCompat() {}

    public static void blocksReceived(ClientLevel level, ChunkPos pos) {
        update(level, pos, true);
    }

    public static void blocksReleased(ClientLevel level, ChunkPos pos) {
        update(level, pos, false);
    }

    private static void update(ClientLevel level, ChunkPos pos, boolean ready) {
        if (!SodiumCompat.isLoaded()) return;
        try {
            Access api = access();
            Object tracker = api.getTracker().invoke(null, level);
            (ready ? api.add() : api.remove()).invoke(tracker, pos.x, pos.z, BLOCK_DATA_READY);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (!reportedFailure) {
                reportedFailure = true;
                LOGGER.warn("Unable to publish remote camera chunk readiness to Sodium", exception);
            }
        }
    }

    private static Access access() throws ReflectiveOperationException {
        Access current = access;
        if (current != null) return current;
        synchronized (SodiumRemoteChunkCompat.class) {
            current = access;
            if (current == null) {
                ClassLoader loader = SodiumRemoteChunkCompat.class.getClassLoader();
                Class<?> holder = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTrackerHolder",
                    true, loader);
                Class<?> tracker = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTracker",
                    true, loader);
                current = new Access(holder.getMethod("get", ClientLevel.class),
                    tracker.getMethod("onChunkStatusAdded", int.class, int.class, int.class),
                    tracker.getMethod("onChunkStatusRemoved", int.class, int.class, int.class));
                access = current;
            }
        }
        return current;
    }

    private record Access(Method getTracker, Method add, Method remove) {}
}
