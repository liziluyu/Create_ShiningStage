package com.shiningstage.create_shining_stage.speaker;

import java.util.List;
import java.util.UUID;

import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.set_top_box.SpeakerRoutes;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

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

    @Nullable
    public UUID getVideoSource() {
        return videoSource;
    }

    @Override
    public void tick() {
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
    protected void write(CompoundTag tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        if (videoSource != null) tag.putUUID("VideoSource", videoSource);
        if (boundMic != null) {
            SpeakerBindingNbt.write(tag, "BoundMic", boundMic);
        }
    }

    @Override
    protected void read(CompoundTag tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        videoSource = tag.hasUUID("VideoSource") ? tag.getUUID("VideoSource") : null;
        boundMic = videoSource == null ? SpeakerBindingNbt.read(tag, "BoundMic") : null;
    }
}
