package com.shiningstage.create_shining_stage;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

@Mod(value = CreateShiningStage.MOD_ID, dist = Dist.CLIENT)
public class CreateShiningStageClient {
    public CreateShiningStageClient(IEventBus modEventBus) {
        modEventBus.addListener(this::clientSetup);
        modEventBus.addListener(this::registerRenderers);
        modEventBus.addListener(this::registerMenuScreens);
        modEventBus.addListener(this::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, ClientCameraFeeds::renderFrame);
        // Create's own binding outlines are refreshed on the client tick (Create's ClientEvents), and
        // the game bus has no mod-event-bus equivalent to register them on.
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class,
            event -> {
                SpeakerBindingOutliner.tick();
                MonitorBindingOutliner.tick();
                ClientCameraViewing.tick();
                ClientStageLighting.tick();
            });
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, event -> {
            if (event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel level) {
                ClientStageLighting.chunkChanged(level, event.getChunk().getPos());
            }
        });
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Unload.class, event -> {
            if (event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel level) {
                ClientStageLighting.chunkChanged(level, event.getChunk().getPos());
            }
        });
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, event -> {
            if (event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel level) {
                ClientStageLighting.unload(level);
                ClientCameraFeeds.reset();
            }
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class,
            event -> {
                StageLightingSettings.resetClient();
                PositionZeroItemPolicy.resetClient();
                ClientCameraFeeds.reset();
            });
    }

    private void clientSetup(FMLClientSetupEvent event) {
        // Use the loading list here, before client setup completes and before a world starts.
        // VanillaRenderingPipeline's constructor updates Iris' global mesh settings.
        if (FMLLoader.getLoadingModList().getModFileById("iris") != null) {
            event.enqueueWork(IrisCameraRenderState::initialize);
        }
    }

    private void registerMenuScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenuTypes.COLD_SPARK_MACHINE.get(), ColdSparkMachineScreen::new);
    }

    private void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> ClientCameraFeeds.reset());
    }

    private void registerRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntityTypes.SPOTLIGHT.get(), SpotlightRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntityTypes.COLD_SPARK_MACHINE.get(), ColdSparkMachineRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntityTypes.POSITION_ZERO.get(), PositionZeroRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntityTypes.MONITOR.get(), MonitorRenderer::new);
    }
}
