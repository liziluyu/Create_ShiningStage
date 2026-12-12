package com.shiningstage.create_shining_stage.mixin.camera;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.shiningstage.create_shining_stage.camera.CameraChunkSubscriptions;
import com.shiningstage.create_shining_stage.camera.CameraEntityTracking;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.ChunkPos;

/** Adds camera viewers to the same recipient list used for block, light, and block-entity deltas. */
@Mixin(ChunkMap.class)
public abstract class CameraChunkMapMixin implements CameraEntityTracking.Registry {
    @Shadow @Final ServerLevel level;
    @Shadow @Final private Int2ObjectMap<?> entityMap;

    @Override
    public void refreshCameraViewer(ServerPlayer player) {
        for (Object tracked : entityMap.values()) ((CameraEntityTracking.Tracked) tracked).refreshCameraViewer(player);
    }

    @Inject(method = "getChunkToSend(J)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("RETURN"), cancellable = true)
    private void createShiningStage$allowLoadedFullRemoteChunk(long key,
            CallbackInfoReturnable<net.minecraft.world.level.chunk.LevelChunk> cir) {
        if (cir.getReturnValue() == null && CameraChunkSubscriptions.hasDesiredChunk(this.level, key)) {
            net.minecraft.world.level.ChunkPos pos = new net.minecraft.world.level.ChunkPos(key);
            net.minecraft.world.level.chunk.LevelChunk loaded = this.level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (loaded != null && loaded.isLightCorrect()) cir.setReturnValue(loaded);
        }
    }

    @Inject(method = "getPlayers(Lnet/minecraft/world/level/ChunkPos;Z)Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void createShiningStage$addCameraViewers(ChunkPos pos, boolean boundaryOnly,
            CallbackInfoReturnable<List<ServerPlayer>> cir) {
        List<ServerPlayer> nativeViewers = cir.getReturnValue();
        List<ServerPlayer> remoteViewers = CameraChunkSubscriptions.viewers(this.level, pos.x, pos.z);
        if (remoteViewers.isEmpty()) return;

        java.util.ArrayList<ServerPlayer> union = new java.util.ArrayList<>(nativeViewers);
        for (ServerPlayer remote : remoteViewers) {
            if (!nativeViewers.contains(remote)) union.add(remote);
        }
        cir.setReturnValue(List.copyOf(union));
    }

    /**
     * Vanilla may stop watching a chunk while a camera still needs it. Preserve both the pending
     * initial send and the client chunk in that case; ordinary native-only drops remain vanilla.
     */
    @org.spongepowered.asm.mixin.injection.Redirect(
        method = "dropChunk(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/ChunkPos;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/PlayerChunkSender;dropChunk(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/ChunkPos;)V"))
    private static void createShiningStage$keepRemoteChunk(PlayerChunkSender sender, ServerPlayer player, ChunkPos pos) {
        if (!CameraChunkSubscriptions.isDesired(player, pos.x, pos.z)) sender.dropChunk(player, pos);
    }
}
