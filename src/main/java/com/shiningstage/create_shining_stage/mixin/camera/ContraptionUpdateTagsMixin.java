package com.shiningstage.create_shining_stage.mixin.camera;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import com.shiningstage.create_shining_stage.camera.ContraptionUpdateTags;
import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

@Mixin(Contraption.class)
public interface ContraptionUpdateTagsMixin extends ContraptionUpdateTags {
    @Override
    @Accessor("updateTags")
    Map<BlockPos, CompoundTag> createShiningStage$getUpdateTags();
}
