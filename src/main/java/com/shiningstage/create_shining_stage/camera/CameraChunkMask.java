package com.shiningstage.create_shining_stage.camera;

import java.util.BitSet;
import java.util.function.LongPredicate;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;

/** A fixed-size square mask of chunks that a camera may need. */
public record CameraChunkMask(long center, BitSet missing) {
    private static final int SIDE = CameraViewing.MAX_CHUNK_RADIUS * 2 + 1;
    private static final int BIT_COUNT = SIDE * SIDE;

    public static CameraChunkMask collect(CameraViewing.Pose pose, LongPredicate needsChunk) {
        ChunkPos center = new ChunkPos(BlockPos.containing(pose.position()));
        BitSet missing = new BitSet(BIT_COUNT);
        int radius = CameraViewing.chunkRadius(pose.range());
        if (pose.range() > 0) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    long chunk = ChunkPos.asLong(center.x + dx, center.z + dz);
                    if (needsChunk.test(chunk)) missing.set(index(dx, dz));
                }
            }
        }
        return new CameraChunkMask(center.toLong(), missing);
    }

    public boolean needs(int x, int z) {
        long dx = (long) x - ChunkPos.getX(center);
        long dz = (long) z - ChunkPos.getZ(center);
        return dx >= -CameraViewing.MAX_CHUNK_RADIUS && dx <= CameraViewing.MAX_CHUNK_RADIUS
            && dz >= -CameraViewing.MAX_CHUNK_RADIUS && dz <= CameraViewing.MAX_CHUNK_RADIUS
            && missing.get(index((int) dx, (int) dz));
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeLong(center);
        buf.writeFixedBitSet(missing, BIT_COUNT);
    }

    public static CameraChunkMask read(FriendlyByteBuf buf) {
        long center = buf.readLong();
        BitSet missing = buf.readFixedBitSet(BIT_COUNT);
        return new CameraChunkMask(center, missing);
    }

    private static int index(int dx, int dz) {
        return (dx + CameraViewing.MAX_CHUNK_RADIUS) * SIDE + dz + CameraViewing.MAX_CHUNK_RADIUS;
    }
}
