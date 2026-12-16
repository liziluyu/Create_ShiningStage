package com.shiningstage.create_shining_stage.camera;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Access to Create's spawn-data copy of captured block entity update tags. */
public interface ContraptionUpdateTags {
    Map<BlockPos, CompoundTag> createShiningStage$getUpdateTags();
}
