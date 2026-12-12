package com.shiningstage.create_shining_stage.monitor;

import java.util.List;
import java.util.UUID;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.camera.CameraBlockEntity;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public class MonitorBlockEntity extends SmartBlockEntity {
    private static final Set<MonitorBlockEntity> CLIENT_MONITORS =
        Collections.newSetFromMap(new WeakHashMap<>());
    @Nullable
    private GlobalPos camera;
    @Nullable
    private UUID cameraId;

    public MonitorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntityTypes.MONITOR.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        Level level = getLevel();
        if (level != null && level.isClientSide) CLIENT_MONITORS.add(this);
        if (level != null && !level.isClientSide) {
            ensureMonitorId();
            MonitorBinding.register(this);
            MonitorBlock.scheduleRefresh(level, worldPosition);
        }
    }

    @Override
    public void tick() {
        super.tick();
        migrateCameraId();
    }

    @Override
    public void invalidate() {
        if (level != null && level.isClientSide) CLIENT_MONITORS.remove(this);
        MonitorBinding.unregister(this);
        super.invalidate();
    }

    private void ensureMonitorId() {
        if (monitorId == null) {
            monitorId = UUID.randomUUID();
            setChanged();
            notifyUpdate();
        }
    }

    @Nullable
    private UUID monitorId;

    @Nullable
    public UUID getMonitorId() {
        if (level != null && !level.isClientSide) ensureMonitorId();
        return monitorId;
    }

    @Nullable
    UUID monitorIdForRegistry() { return monitorId; }

    @Nullable
    public static MonitorBlockEntity findClient(Level level, UUID id) {
        for (MonitorBlockEntity monitor : CLIENT_MONITORS) {
            if (!monitor.isRemoved() && monitor.level == level && id.equals(monitor.monitorId)
                && level.hasChunkAt(monitor.getBlockPos()) && level.getBlockEntity(monitor.getBlockPos()) == monitor) return monitor;
        }
        return null;
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    @Nullable
    public GlobalPos getCamera() {
        return camera;
    }

    public void setCamera(@Nullable GlobalPos camera) {
        setCamera(camera, null);
    }

    public void setCamera(@Nullable GlobalPos camera, @Nullable UUID cameraId) {
        this.camera = camera;
        this.cameraId = camera == null ? null : cameraId;
        notifyUpdate();
    }

    @Nullable
    public UUID getCameraId() {
        return cameraId;
    }

    private void migrateCameraId() {
        if (cameraId != null || camera == null || level == null || level.isClientSide
            || !camera.dimension().equals(level.dimension()) || !level.hasChunkAt(camera.pos())) return;
        if (level.getBlockEntity(camera.pos()) instanceof CameraBlockEntity cameraEntity) {
            UUID id = cameraEntity.getCameraId();
            if (id != null) setCamera(camera, id);
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (camera != null) {
            GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, camera).result()
                .ifPresent(encoded -> tag.put("Camera", encoded));
        }
        if (cameraId != null) tag.putUUID("CameraId", cameraId);
        if (monitorId != null) tag.putUUID("MonitorId", monitorId);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        camera = tag.contains("Camera")
            ? GlobalPos.CODEC.parse(NbtOps.INSTANCE, tag.get("Camera")).result().orElse(null)
            : null;
        cameraId = tag.hasUUID("CameraId") ? tag.getUUID("CameraId") : null;
        monitorId = tag.hasUUID("MonitorId") ? tag.getUUID("MonitorId") : null;
    }
}
