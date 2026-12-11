package com.shiningstage.create_shining_stage;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Stable identity for a camera, retained when Create or Sable captures the block entity. */
public class CameraBlockEntity extends SmartBlockEntity {
    private static final Set<CameraBlockEntity> CLIENT_CAMERAS =
        Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<CameraBlockEntity> SERVER_CAMERAS =
        Collections.newSetFromMap(new WeakHashMap<>());

    @Nullable
    private UUID cameraId;

    public CameraBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntityTypes.CAMERA.get(), pos, state);
    }

    @Override
    public void addBehaviours(java.util.List<BlockEntityBehaviour> behaviours) {
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null) return;
        if (level.isClientSide) {
            CLIENT_CAMERAS.add(this);
        } else {
            ensureCameraId();
            SERVER_CAMERAS.add(this);
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (level != null && level.isClientSide) CLIENT_CAMERAS.remove(this);
        if (level != null && !level.isClientSide) SERVER_CAMERAS.remove(this);
    }

    /** Server-created identity; the client only learns it from BE synchronization. */
    @Nullable
    public UUID getCameraId() {
        if (level != null && !level.isClientSide) ensureCameraId();
        return cameraId;
    }

    private void ensureCameraId() {
        if (cameraId != null) return;
        cameraId = UUID.randomUUID();
        setChanged();
        notifyUpdate();
    }

    /** Find a loaded camera by identity without requesting or scanning chunks. */
    @Nullable
    public static CameraBlockEntity find(Level level, UUID id) {
        for (CameraBlockEntity camera : level.isClientSide ? CLIENT_CAMERAS : SERVER_CAMERAS) {
            if (!camera.isRemoved() && camera.level == level && id.equals(camera.cameraId)
                && level.hasChunkAt(camera.getBlockPos()) && level.getBlockEntity(camera.getBlockPos()) == camera) return camera;
        }
        return null;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (cameraId != null) tag.putUUID("CameraId", cameraId);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        cameraId = tag.hasUUID("CameraId") ? tag.getUUID("CameraId") : null;
    }
}
