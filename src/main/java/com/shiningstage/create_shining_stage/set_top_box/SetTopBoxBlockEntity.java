package com.shiningstage.create_shining_stage.set_top_box;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.camera.CameraBlock;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public final class SetTopBoxBlockEntity extends SmartBlockEntity {
    private static final Map<Level, Map<UUID, WeakReference<SetTopBoxBlockEntity>>> LOADED = new WeakHashMap<>();
    private UUID sourceId;
    private VideoState state = VideoState.EMPTY;
    @Nullable private CameraBlock.PendingBinding pending;

    public SetTopBoxBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntityTypes.SET_TOP_BOX.get(), pos, state);
    }

    @Override public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    public void deferBinding(CameraBlock.PendingBinding binding) { pending = binding; }
    @Nullable public CameraBlock.PendingBinding pendingBinding() { return pending; }
    public void commitBinding() {
        CameraBlock.PendingBinding binding = pending;
        pending = null;
        if (binding != null) binding.commit(this);
    }

    public UUID getSourceId() {
        if (sourceId == null && level != null && !level.isClientSide) {
            sourceId = UUID.randomUUID();
            notifyUpdate();
        }
        return sourceId;
    }

    VideoState video() { return state; }
    void setVideo(VideoState next) {
        state = next;
        setChanged();
    }

    private void register() {
        if (level != null && !level.isClientSide && sourceId != null)
            LOADED.computeIfAbsent(level, ignored -> new HashMap<>()).put(sourceId, new WeakReference<>(this));
    }

    @Override public void onLoad() {
        super.onLoad();
        getSourceId();
        register();
    }

    @Override public void invalidate() {
        if (level != null && !level.isClientSide && sourceId != null) {
            var boxes = LOADED.get(level);
            if (boxes != null) boxes.computeIfPresent(sourceId, (id, ref) -> ref.get() == this ? null : ref);
        }
        super.invalidate();
    }

    @Nullable public static SetTopBoxBlockEntity find(Level level, UUID id) {
        if (level.isClientSide || id == null) return null;
        var ref = LOADED.getOrDefault(level, Map.of()).get(id);
        var box = ref == null ? null : ref.get();
        if (box == null || box.isRemoved() || !id.equals(box.sourceId)) return null;
        BlockPos pos = box.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntity(pos) == box ? box : null;
    }

    @Override protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (sourceId != null) tag.putUUID("SourceId", sourceId);
        if (!clientPacket && state.durationMs() > 0) tag.put("Video", state.save());
    }

    @Override protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        sourceId = tag.hasUUID("SourceId") ? tag.getUUID("SourceId") : null;
        if (!clientPacket) state = VideoState.read(tag.getCompound("Video"));
        register();
    }
}
