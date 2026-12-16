package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;

import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Contraption.class, remap = false)
public abstract class ContraptionMonitorIndexMixin {
    @Inject(
        method = "readNBT(Lnet/minecraft/world/level/Level;Lnet/minecraft/nbt/CompoundTag;Z)V",
        at = @At("TAIL"))
    private void createShiningStage$invalidateMonitorIndex(Level level, CompoundTag tag, boolean spawnData,
                                                            CallbackInfo ci) {
        ContraptionEndpointIndex.reloaded((Contraption) (Object) this);
    }
}
