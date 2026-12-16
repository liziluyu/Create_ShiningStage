package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ClientCameraChunks;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class CameraClientPacketMixin {
    // After ensureRunningOnSameThread, before *both* chunk removal and queued light removal.
    @Inject(method = "handleForgetLevelChunk", cancellable = true,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;drop(II)V"))
    private void shiningstage$keepCameraChunk(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        if (ClientCameraChunks.contains(packet.getX(), packet.getZ())) ci.cancel();
    }
}
