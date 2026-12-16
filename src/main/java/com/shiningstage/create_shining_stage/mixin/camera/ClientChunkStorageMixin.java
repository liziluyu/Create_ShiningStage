package com.shiningstage.create_shining_stage.mixin.camera;

import java.util.concurrent.atomic.AtomicReferenceArray;

import com.shiningstage.create_shining_stage.camera.ClientCameraChunks;

import net.minecraft.world.level.chunk.LevelChunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.client.multiplayer.ClientChunkCache$Storage")
abstract class ClientChunkStorageMixin {
    @Accessor("chunks") protected abstract AtomicReferenceArray<LevelChunk> shiningstage$chunks();

    @Inject(method = "replace(ILnet/minecraft/world/level/chunk/LevelChunk;)V", at = @At("HEAD"))
    private void shiningstage$retainOverwrittenChunk(int index, LevelChunk replacement, CallbackInfo ci) {
        LevelChunk previous = shiningstage$chunks().get(index);
        if (previous != null && (replacement == null || !previous.getPos().equals(replacement.getPos()))) {
            ClientCameraChunks.retain(previous);
        }
    }

    @Inject(method = "replace(ILnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/chunk/LevelChunk;)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("HEAD"))
    private void shiningstage$retainConditionallyRemovedChunk(int index, LevelChunk expected, LevelChunk replacement,
            CallbackInfoReturnable<LevelChunk> cir) {
        if (expected != null && (replacement == null || !expected.getPos().equals(replacement.getPos()))) {
            ClientCameraChunks.retain(expected);
        }
    }
}
