package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AbstractContraptionEntity.class, remap = false)
public abstract class AbstractContraptionSetBlockMixin {
    @Inject(
        method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$StructureBlockInfo;)V",
        at = @At("TAIL"))
    private void createShiningStage$invalidateCapturedBlockIndices(BlockPos localPos, StructureBlockInfo info,
                                                                    CallbackInfo ci) {
        ContraptionEndpointIndex.blockChanged((AbstractContraptionEntity) (Object) this, localPos, info);
    }
}
