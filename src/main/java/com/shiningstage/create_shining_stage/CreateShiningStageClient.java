package com.shiningstage.create_shining_stage;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import com.shiningstage.create_shining_stage.set_top_box.VideoClient;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;
import com.shiningstage.create_shining_stage.camera.ClientCameraViewing;
import com.shiningstage.create_shining_stage.camera.ClientCameraTerrain;
import com.shiningstage.create_shining_stage.monitor.MonitorBindingOutliner;
import com.shiningstage.create_shining_stage.monitor.MonitorRenderer;

/** Forge client-only lifecycle and renderer registration. */
@Mod.EventBusSubscriber(modid = CreateShiningStage.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CreateShiningStageClient {
    private CreateShiningStageClient() {}

    @SubscribeEvent
    public static void onModelBake(ModelEvent.ModifyBakingResult event) {
        SpotlightModel.onModelBake(event);
        StageLightModel.onModelBake(event);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntityTypes.SPOTLIGHT.get(), SpotlightRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntityTypes.COLD_SPARK_MACHINE.get(), ColdSparkMachineRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntityTypes.POSITION_ZERO.get(), PositionZeroRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntityTypes.MONITOR.get(), MonitorRenderer::new);
    }

    @SubscribeEvent
    public static void registerMenuScreens(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(ModMenuTypes.COLD_SPARK_MACHINE.get(), ColdSparkMachineScreen::new));
    }

    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> ClientCameraFeeds.reset());
    }

    @Mod.EventBusSubscriber(modid = CreateShiningStage.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ForgeEvents {
        private ForgeEvents() {}
        @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
            if (event.phase == TickEvent.Phase.END) {
                SpeakerBindingOutliner.tick();
                MonitorBindingOutliner.tick();
                ClientCameraViewing.tick();
                VideoClient.tick();
                ClientStageLighting.tick();
                SpotlightRenderer.tickOcclusionCache();
            }
        }
        @SubscribeEvent public static void renderTick(TickEvent.RenderTickEvent event) {
            ClientCameraFeeds.renderFrame(event);
        }
        @SubscribeEvent public static void chunkLoad(ChunkEvent.Load event) {
            if (event.getLevel() instanceof ClientLevel level) {
                ClientStageLighting.chunkChanged(level, event.getChunk().getPos());
                ClientCameraTerrain.chunkChanged(event.getChunk().getPos());
            }
        }
        @SubscribeEvent public static void chunkUnload(ChunkEvent.Unload event) {
            if (event.getLevel() instanceof ClientLevel level) {
                ClientStageLighting.chunkChanged(level, event.getChunk().getPos());
                SpotlightRenderer.chunkUnloaded(level, event.getChunk().getPos());
            }
        }
        @SubscribeEvent public static void levelUnload(LevelEvent.Unload event) {
            if (event.getLevel() instanceof ClientLevel level) {
                ClientStageLighting.unload(level);
                ClientCameraFeeds.reset();
                SpotlightRenderer.clearOcclusionCache();
            }
        }
        @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            StageLightingSettings.resetClient();
            PositionZeroItemPolicy.resetClient();
            VideoClient.disconnect();
            ClientCameraFeeds.reset();
            SpotlightRenderer.clearOcclusionCache();
        }
    }
}
