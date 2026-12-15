package com.shiningstage.create_shining_stage.mixin.camera;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.shiningstage.create_shining_stage.camera.ClientCameraTerrain;
import com.shiningstage.create_shining_stage.camera.CameraPerspectiveContext;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Supplies a stable vanilla section grid for each remote Veil camera. */
@Mixin(LevelRenderer.class)
abstract class RemoteCameraTerrainMixin {
    @Shadow @Nullable private ViewArea viewArea;
    @Shadow @Nullable private SectionRenderDispatcher sectionRenderDispatcher;

    @WrapMethod(method = "renderLevel")
    private void shiningstage$renderWithRemoteTerrain(DeltaTracker deltaTracker, boolean renderBlockOutline,
            Camera camera, GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f pose,
            Matrix4f projection, Operation<Void> original) {
        CameraPerspectiveContext.Snapshot context = CameraPerspectiveContext.current();
        if (context == null || this.viewArea == null || this.sectionRenderDispatcher == null) {
            original.call(deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, pose, projection);
            return;
        }
        ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null || foundry.veil.api.compat.SodiumCompat.isLoaded()) {
            original.call(deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, pose, projection);
            return;
        }

        ViewArea playerArea = this.viewArea;
        ViewArea cameraArea = ClientCameraTerrain.area(level, (LevelRenderer) (Object) this,
            this.sectionRenderDispatcher, context.source(), BlockPos.containing(context.position()),
            context.rangeChunks());
        this.viewArea = cameraArea;
        try {
            original.call(deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, pose, projection);
        } finally {
            if (this.viewArea == cameraArea) {
                this.viewArea = playerArea;
            } else {
                // allChanged already released the installed grid and repointed the occlusion graph.
                // The displaced player grid was invisible to it and is ours to release.
                CameraPerspectiveContext.reportFailure("Vanilla terrain rebuilt during a camera pass");
                ClientCameraTerrain.forgetReleasedArea(context.source(), cameraArea);
                if (this.viewArea != playerArea) playerArea.releaseAllBuffers();
            }
        }
    }

    @Inject(method = "addRecentlyCompiledSection", at = @At("HEAD"), cancellable = true)
    private void shiningstage$keepRemoteCompilationOutOfMainGraph(
            SectionRenderDispatcher.RenderSection section, CallbackInfo ci) {
        // Veil owns the graph while a camera render is active. A completion drained during the
        // ordinary view must not insert a remote section into the player's persistent graph.
        if (ClientCameraTerrain.isRemoteSection(section)) ci.cancel();
    }

    @Inject(method = "onChunkLoaded", at = @At("HEAD"))
    private void shiningstage$dirtyRemoteChunk(ChunkPos chunk, CallbackInfo ci) {
        ClientCameraTerrain.chunkChanged(chunk);
    }

    @Inject(method = "setSectionDirty(IIIZ)V",
            at = @At("HEAD"))
    private void shiningstage$dirtyRemoteSection(int x, int y, int z, boolean important, CallbackInfo ci) {
        ClientCameraTerrain.sectionChanged(x, y, z, important);
    }
}
