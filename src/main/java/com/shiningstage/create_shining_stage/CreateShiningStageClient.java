package com.shiningstage.create_shining_stage;

import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;
import com.shiningstage.create_shining_stage.camera.ClientCameraTerrain;
import com.shiningstage.create_shining_stage.camera.ClientCameraViewing;
import com.shiningstage.create_shining_stage.cold_spark_machine.ColdSparkMachineRenderer;
import com.shiningstage.create_shining_stage.cold_spark_machine.ColdSparkMachineScreen;
import com.shiningstage.create_shining_stage.lighting.ClientStageLighting;
import com.shiningstage.create_shining_stage.lighting.StageLightingSettings;
import com.shiningstage.create_shining_stage.monitor.MonitorBindingOutliner;
import com.shiningstage.create_shining_stage.monitor.MonitorRenderer;
import com.shiningstage.create_shining_stage.position_zero.PositionZeroItemPolicy;
import com.shiningstage.create_shining_stage.position_zero.PositionZeroRenderer;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.registry.ModMenuTypes;
import com.shiningstage.create_shining_stage.set_top_box.VideoClient;
import com.shiningstage.create_shining_stage.speaker.SpeakerBindingOutliner;
import com.shiningstage.create_shining_stage.spotlight.SpotlightModel;
import com.shiningstage.create_shining_stage.spotlight.SpotlightRenderer;
import com.shiningstage.create_shining_stage.stage_light.StageLightModel;

import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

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
            if (event.phase == TickEvent.Phase.START) SpotlightRenderer.beginFrame();
            ClientCameraFeeds.renderFrame(event);
        }
        @SubscribeEvent public static void chunkLoad(ChunkEvent.Load event) {
            if (event.getLevel() instanceof ClientLevel level) {
                ClientStageLighting.chunkChanged(level, event.getChunk().getPos());
                ClientCameraTerrain.chunkChanged(level, event.getChunk().getPos());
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
