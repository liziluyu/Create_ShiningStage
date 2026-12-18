package com.shiningstage.create_shining_stage.mixin.camera;

import java.util.function.Consumer;

import com.shiningstage.create_shining_stage.camera.ClientCameraChunks;

import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.ChunkEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkCache.class)
abstract class ClientChunkCacheMixin {
    @Accessor("level") protected abstract ClientLevel shiningstage$level();

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("RETURN"), cancellable = true)
    private void shiningstage$getRemoteChunk(int x, int z, ChunkStatus status, boolean create,
            CallbackInfoReturnable<LevelChunk> cir) {
        LevelChunk current = cir.getReturnValue();
        if (current == null || current instanceof EmptyLevelChunk) {
            LevelChunk remote = ClientCameraChunks.get(shiningstage$level(), x, z);
            if (remote != null) cir.setReturnValue(remote);
        }
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"), cancellable = true)
    private void shiningstage$decodeRemoteChunk(int x, int z, FriendlyByteBuf buffer, CompoundTag tag,
            Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer,
            CallbackInfoReturnable<LevelChunk> cir) {
        ClientLevel level = shiningstage$level();
        if (!ClientCameraChunks.takeIncoming(level, x, z)) return;
        // The player or Farsight may have filled this hole while the request was queued.
        LevelChunk current = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        if (current != null && !(current instanceof EmptyLevelChunk) && current != ClientCameraChunks.get(level, x, z)) {
            cir.setReturnValue(current);
            return;
        }
        ChunkPos pos = new ChunkPos(x, z);
        LevelChunk chunk = new LevelChunk(level, pos);
        chunk.replaceWithPacketData(buffer, tag, consumer);
        ClientCameraChunks.put(level, chunk);
        level.onChunkLoaded(pos);
        MinecraftForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
        cir.setReturnValue(chunk);
    }

    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void shiningstage$releaseStaleRemoteCopy(int x, int z, FriendlyByteBuf buffer, CompoundTag tag,
            Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer,
            CallbackInfoReturnable<LevelChunk> cir) {
        if (cir.getReturnValue() != null)
            ClientCameraChunks.nativeArrived(shiningstage$level(), cir.getReturnValue());
    }

    @Inject(method = "replaceBiomes", at = @At("HEAD"), cancellable = true)
    private void shiningstage$updateRemoteBiomes(int x, int z, FriendlyByteBuf buffer, CallbackInfo ci) {
        LevelChunk chunk = ClientCameraChunks.get(shiningstage$level(), x, z);
        if (chunk == null) return;
        chunk.replaceBiomes(buffer);
        ci.cancel();
    }
}
