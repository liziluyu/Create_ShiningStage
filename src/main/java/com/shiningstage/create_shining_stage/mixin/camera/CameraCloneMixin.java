package com.shiningstage.create_shining_stage.mixin.camera;

import java.util.UUID;
import java.util.function.Predicate;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.shiningstage.create_shining_stage.camera.CameraBlockEntity;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlockEntity;
import com.shiningstage.create_shining_stage.monitor.MonitorBlockEntity;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.commands.CloneCommands;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Change only the copy's own identity. A copied monitor still watches its original source. */
@Mixin(CloneCommands.class)
abstract class CameraCloneMixin {
    @Inject(method = "clone", at = @At("HEAD"))
    private static void shiningStage$rememberMode(CommandSourceStack source, @Coerce Object begin,
            @Coerce Object end, @Coerce Object target, Predicate<?> filter, @Coerce Object mode,
            CallbackInfoReturnable<Integer> callback, @Share("moving") LocalBooleanRef moving) {
        moving.set("MOVE".equals(((Enum<?>) mode).name()));
    }

    @WrapOperation(method = "clone", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/BlockEntity;saveCustomOnly(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;"))
    private static CompoundTag shiningStage$assignCopyIdentity(BlockEntity original, HolderLookup.Provider registries,
            Operation<CompoundTag> save, @Share("moving") LocalBooleanRef moving) {
        CompoundTag copy = save.call(original, registries);
        if (!moving.get()) {
            if (original instanceof CameraBlockEntity) copy.putUUID("CameraId", UUID.randomUUID());
            if (original instanceof SetTopBoxBlockEntity) copy.putUUID("SourceId", UUID.randomUUID());
            if (original instanceof MonitorBlockEntity) copy.putUUID("MonitorId", UUID.randomUUID());
        }
        return copy;
    }
}
