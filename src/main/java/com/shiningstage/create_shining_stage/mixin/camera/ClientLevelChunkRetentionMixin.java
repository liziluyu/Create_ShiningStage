package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.ClientCameraTerrain;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientLevelChunkRetentionMixin {
    @Inject(method = "unload", at = @At("HEAD"))
    private void shiningstage$removeCameraMesh(LevelChunk chunk, CallbackInfo ci) {
        ClientCameraTerrain.chunkRemoved((ClientLevel) (Object) this, chunk.getPos());
    }
}
