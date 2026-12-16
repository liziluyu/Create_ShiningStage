package com.shiningstage.create_shining_stage.speaker;

import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.set_top_box.SpeakerRoutes;
import net.minecraft.server.level.ServerLevel;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.block.state.BlockState;

public class SpeakerBlockEntity extends SmartBlockEntity {
    /** Microphone this speaker is bound to, if any. Unbound speakers stay silent decoration. */
    private GlobalPos boundMic;
    @Nullable private UUID videoSource;

    public SpeakerBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModBlockEntityTypes.SPEAKER.get(), pos, blockState);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        // No behaviours: speakers have no adjustable values; binding state lives in plain fields.
    }

    public GlobalPos getBoundMic() {
        return boundMic;
    }

    @Nullable public UUID getVideoSource() { return videoSource; }

    @Override public void tick() {
        super.tick();
        if (videoSource != null && level instanceof ServerLevel server)
            SpeakerRoutes.placed(server, worldPosition, videoSource);
    }

    public void bindVideo(UUID id) {
        boundMic = null;
        videoSource = id;
        notifyUpdate();
    }

    public void bindTo(GlobalPos boundMic) {
        videoSource = null;
        this.boundMic = boundMic;
        notifyUpdate();
    }

    public void clearBinding() {
        boundMic = null;
        notifyUpdate();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (boundMic != null) {
            GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, boundMic).result()
                .ifPresent(encoded -> tag.put("BoundMic", encoded));
        }
        if (videoSource != null) tag.putUUID("VideoSource", videoSource);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        boundMic = tag.contains("BoundMic")
            ? GlobalPos.CODEC.parse(NbtOps.INSTANCE, tag.get("BoundMic")).result().orElse(null)
            : null;
        videoSource = tag.hasUUID("VideoSource") ? tag.getUUID("VideoSource") : null;
        if (videoSource != null) boundMic = null;
    }
}
