package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ClientCameraChunks;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.function.Consumer;

@Mixin(ClientChunkCache.class)
abstract class ClientChunkCacheMixin {
    @Shadow @Final ClientLevel level;
    @Shadow private static int calculateStorageRange(int viewDistance) { throw new AssertionError(); }
    @Unique private int shiningstage$viewCenterX;
    @Unique private int shiningstage$viewCenterZ;
    @Unique private int shiningstage$viewRadius;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void shiningstage$initializeFootprint(ClientLevel level, int viewDistance, CallbackInfo ci) {
        shiningstage$viewRadius = calculateStorageRange(viewDistance);
    }

    @Inject(method = "updateViewCenter", at = @At("HEAD"))
    private void shiningstage$moveFootprint(int x, int z, CallbackInfo ci) {
        ClientCameraChunks.retainDesiredChunks(level);
        shiningstage$viewCenterX = x;
        shiningstage$viewCenterZ = z;
    }

    @Inject(method = "updateViewRadius", at = @At("HEAD"))
    private void shiningstage$resizeFootprint(int viewDistance, CallbackInfo ci) {
        ClientCameraChunks.retainDesiredChunks(level);
        shiningstage$viewRadius = calculateStorageRange(viewDistance);
    }

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("RETURN"), cancellable = true)
    private void shiningstage$getRemoteChunk(int x, int z, ChunkStatus status, boolean create,
            CallbackInfoReturnable<LevelChunk> cir) {
        LevelChunk current = cir.getReturnValue();
        if ((current == null || current instanceof EmptyLevelChunk) && ClientCameraChunks.contains(x, z)) {
            LevelChunk remote = ClientCameraChunks.get(level, x, z);
            if (remote != null) cir.setReturnValue(remote);
        }
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"), cancellable = true)
    private void shiningstage$decodeRemoteChunk(int x, int z, FriendlyByteBuf buffer, CompoundTag tag,
            Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer,
            CallbackInfoReturnable<LevelChunk> cir) {
        if (!ClientCameraChunks.contains(x, z) || isInNativeRing(x, z)) return;
        ChunkPos pos = new ChunkPos(x, z);
        LevelChunk chunk = ClientCameraChunks.get(level, x, z);
        boolean fresh = chunk == null;
        if (fresh) chunk = new LevelChunk(level, pos);
        chunk.replaceWithPacketData(buffer, tag, consumer);
        ClientCameraChunks.put(level, chunk);
        // Vanilla also runs these callbacks when a full packet refreshes an existing chunk.
        level.onChunkLoaded(pos);
        NeoForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
        cir.setReturnValue(chunk);
    }

    @ModifyExpressionValue(method = "replaceWithPacketData",
        at = @At(value = "NEW", target = "net/minecraft/world/level/chunk/LevelChunk"), require = 0)
    private LevelChunk shiningstage$reuseRetainedChunk(LevelChunk created) {
        ChunkPos pos = created.getPos();
        if (!ClientCameraChunks.contains(pos.x, pos.z) || !isInNativeRing(pos.x, pos.z)) return created;
        LevelChunk retained = ClientCameraChunks.get(level, pos.x, pos.z);
        return retained == null ? created : retained;
    }

    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void shiningstage$releaseStaleRemoteCopy(int x, int z, FriendlyByteBuf buffer, CompoundTag tag,
            Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer,
            CallbackInfoReturnable<LevelChunk> cir) {
        if (ClientCameraChunks.contains(x, z) && isInNativeRing(x, z)) {
            ClientCameraChunks.nativeArrived(level, cir.getReturnValue());
        }
    }

    @Inject(method = "replaceBiomes", at = @At("HEAD"), cancellable = true)
    private void shiningstage$updateRemoteBiomes(int x, int z, FriendlyByteBuf buffer, CallbackInfo ci) {
        if (!ClientCameraChunks.contains(x, z) || isInNativeRing(x, z)) return;
        LevelChunk chunk = ClientCameraChunks.get(level, x, z);
        if (chunk != null) chunk.replaceBiomes(buffer);
        ci.cancel();
    }

    @Inject(method = "drop", at = @At("HEAD"), cancellable = true)
    private void shiningstage$keepDesiredChunk(ChunkPos pos, CallbackInfo ci) {
        if (ClientCameraChunks.contains(pos.x, pos.z)) ci.cancel();
    }

    @Unique
    private boolean isInNativeRing(int x, int z) {
        return Math.abs(x - shiningstage$viewCenterX) <= shiningstage$viewRadius
            && Math.abs(z - shiningstage$viewCenterZ) <= shiningstage$viewRadius;
    }
}
