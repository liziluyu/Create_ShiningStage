package com.shiningstage.create_shining_stage.camera;

import java.util.Comparator;
import java.util.UUID;

import net.minecraft.core.BlockPos;

import org.jetbrains.annotations.Nullable;

/** A moving lens keeps its identity even if monitors recorded different binding positions. */
public record CameraSourceKey(BlockPos camera, @Nullable UUID cameraId) {
    static final Comparator<CameraSourceKey> ORDER = Comparator
        .comparing(CameraSourceKey::cameraId, Comparator.nullsLast(UUID::compareTo))
        .thenComparing(key -> key.cameraId == null ? key.camera : BlockPos.ZERO);

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof CameraSourceKey key)) return false;
        return cameraId != null ? cameraId.equals(key.cameraId)
            : key.cameraId == null && camera.equals(key.camera);
    }

    @Override
    public int hashCode() {
        return cameraId == null ? camera.hashCode() : cameraId.hashCode();
    }
}
