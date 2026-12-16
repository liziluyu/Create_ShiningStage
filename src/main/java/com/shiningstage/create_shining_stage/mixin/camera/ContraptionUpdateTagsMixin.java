package com.shiningstage.create_shining_stage.mixin.camera;

import java.util.Map;

import com.shiningstage.create_shining_stage.camera.ContraptionUpdateTags;

import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = Contraption.class, remap = false)
public interface ContraptionUpdateTagsMixin extends ContraptionUpdateTags {
    @Override
    @Accessor(value = "updateTags", remap = false)
    Map<BlockPos, CompoundTag> createShiningStage$getUpdateTags();
}
