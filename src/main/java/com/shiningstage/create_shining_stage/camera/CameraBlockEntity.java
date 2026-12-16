package com.shiningstage.create_shining_stage.camera;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;

import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Stable identity for a camera, retained when Create or Sable captures the block entity. */
public class CameraBlockEntity extends SmartBlockEntity {
    private static final Set<CameraBlockEntity> CLIENT_CAMERAS =
        Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<CameraBlockEntity> SERVER_CAMERAS =
        Collections.newSetFromMap(new WeakHashMap<>());

    @Nullable
    private UUID cameraId;
    private ScrollValueBehaviour range;
    @Nullable private CameraBlock.PendingBinding pendingBinding;

    // Transient, owned by the newly placed block only. Snapshot rollback discards it with the BE.
    void deferBinding(CameraBlock.PendingBinding binding) {
        pendingBinding = binding;
    }

    @Nullable
    CameraBlock.PendingBinding pendingBinding() {
        return pendingBinding;
    }

    void commitBinding() {
        CameraBlock.PendingBinding binding = pendingBinding;
        pendingBinding = null;
        if (binding != null) binding.commit(this);
    }

    public CameraBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntityTypes.CAMERA.get(), pos, state);
    }

    @Override
    public void addBehaviours(java.util.List<BlockEntityBehaviour> behaviours) {
        range = new ScrollValueBehaviour(
            Component.translatable("block.create_shining_stage.camera.range"),
            this, new CameraRangeValueBoxTransform()) {
            @Override
            public boolean bypassesInput(ItemStack mainhandItem) {
                return mainhandItem.getItem() instanceof BlockItem;
            }
        }.between(CameraRange.MIN, CameraRange.MAX);
        // SmartBlockEntity invokes addBehaviours from its constructor, before this class's fields initialize.
        range.value = CameraRange.DEFAULT;
        behaviours.add(range);
    }

    /** Effective persisted camera range in chunks. */
    public int getRange() {
        return CameraRange.clamp(range == null ? CameraRange.DEFAULT : range.getValue());
    }

    /** Range stored by ScrollValueBehaviour in a contraption's captured block entity data. */
    public static int readRange(CompoundTag tag) {
        return CameraRange.clamp(tag.contains("ScrollValue")
            ? tag.getInt("ScrollValue") : CameraRange.DEFAULT);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null) return;
        if (level.isClientSide) {
            range.value = CameraRange.clamp(range.getValue());
            CLIENT_CAMERAS.add(this);
        } else {
            // Older saves and assembled structures may load without a neighbor update.
            BlockState state = getBlockState();
            BlockState mounted = CameraBlock.withMount(state, level.getBlockState(worldPosition.below()));
            if (mounted != state && level.getBlockEntity(worldPosition) == this)
                level.setBlock(worldPosition, mounted, Block.UPDATE_CLIENTS);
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
            if (camera.isRemoved() || camera.level != level || !id.equals(camera.cameraId)) continue;
            BlockPos pos = camera.getBlockPos();
            var loaded = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (loaded != null && loaded.getBlockEntity(pos) == camera) return camera;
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
        int savedRange = readRange(tag);
        if (range != null) range.value = CameraRange.clamp(savedRange);
    }
}
