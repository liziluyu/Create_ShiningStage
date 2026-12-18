package com.shiningstage.create_shining_stage;

import com.mojang.logging.LogUtils;

import com.shiningstage.create_shining_stage.camera.CameraBlock;
import com.shiningstage.create_shining_stage.camera.CameraChunkSubscriptions;
import com.shiningstage.create_shining_stage.camera.CameraClientConfig;
import com.shiningstage.create_shining_stage.camera.CameraEntityTracking;
import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.compat.ywzj_midi.LimitlessConcertCompat;
import com.shiningstage.create_shining_stage.datagen.ShiningStageRecipeProvider;
import com.shiningstage.create_shining_stage.lighting.StageLightingSettings;
import com.shiningstage.create_shining_stage.microphone.MicrophoneMovementBehaviour;
import com.shiningstage.create_shining_stage.monitor.MonitorMovingInteractionBehaviour;
import com.shiningstage.create_shining_stage.monitor.MonitorTopologyLifecycle;
import com.shiningstage.create_shining_stage.pole.PoleModelProvider;
import com.shiningstage.create_shining_stage.position_zero.PositionZeroItemPolicy;
import com.shiningstage.create_shining_stage.redstone.StageRedstoneNetwork;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.registry.ModCreativeTabs;
import com.shiningstage.create_shining_stage.registry.ModItems;
import com.shiningstage.create_shining_stage.registry.ModMenuTypes;
import com.shiningstage.create_shining_stage.registry.StageNetwork;
import com.shiningstage.create_shining_stage.set_top_box.SpeakerRoutes;
import com.shiningstage.create_shining_stage.set_top_box.VideoNetwork;
import com.shiningstage.create_shining_stage.sound.SoundRelayHandler;
import com.shiningstage.create_shining_stage.speaker.SpeakerMovementBehaviour;
import com.shiningstage.create_shining_stage.speaker.SpeakerMovingInteractionBehaviour;
import com.shiningstage.create_shining_stage.truss.TrussBlock;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import com.simibubi.create.api.contraption.BlockMovementChecks;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import org.slf4j.Logger;

@Mod(CreateShiningStage.MOD_ID)
public final class CreateShiningStage {
    public static final String MOD_ID = "create_shining_stage";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CreateShiningStage(FMLJavaModLoadingContext context) {
        IEventBus bus = context.getModEventBus();
        ModBlocks.BLOCKS.register(bus);
        ModBlocks.ITEMS.register(bus);
        ModItems.ITEMS.register(bus);
        ModBlockEntityTypes.BLOCK_ENTITIES.register(bus);
        ModMenuTypes.MENU_TYPES.register(bus);
        ModCreativeTabs.CREATIVE_TABS.register(bus);
        StageNetwork.register();
        VideoNetwork.register();
        bus.addListener(this::commonSetup);
        bus.addListener(this::gatherData);
        bus.addListener(PositionZeroItemPolicy::onConfigLoading);
        bus.addListener(PositionZeroItemPolicy::onConfigReloading);
        bus.addListener(StageLightingSettings::onConfigLoading);
        bus.addListener(StageLightingSettings::onConfigReloading);
        bus.addListener(VideoNetwork::onConfigReloading);
        MinecraftForge.EVENT_BUS.addListener(VideoNetwork::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(VideoNetwork::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(SoundRelayHandler::onAtPosition);
        MinecraftForge.EVENT_BUS.addListener(SoundRelayHandler::onAtEntity);
        MinecraftForge.EVENT_BUS.addListener(StageRedstoneNetwork::onNeighborNotify);
        MinecraftForge.EVENT_BUS.addListener(StageRedstoneNetwork::onChunkLoad);
        MinecraftForge.EVENT_BUS.addListener(StageRedstoneNetwork::onChunkUnload);
        MinecraftForge.EVENT_BUS.addListener(StageRedstoneNetwork::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(SpeakerRoutes::publish);
        MinecraftForge.EVENT_BUS.addListener(MonitorTopologyLifecycle::onChunkLoad);
        MinecraftForge.EVENT_BUS.addListener(MonitorTopologyLifecycle::onChunkUnload);
        MinecraftForge.EVENT_BUS.addListener(MonitorTopologyLifecycle::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ContraptionEndpointIndex::onEntityJoin);
        MinecraftForge.EVENT_BUS.addListener(ContraptionEndpointIndex::onEntityLeave);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, CameraBlock::validatePlacement);
        MinecraftForge.EVENT_BUS.addListener(CameraEntityTracking::onEntityLeave);
        MinecraftForge.EVENT_BUS.addListener(CameraViewing::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(CameraChunkSubscriptions::onChunkUnload);
        MinecraftForge.EVENT_BUS.addListener(CameraViewing::onLogout);
        MinecraftForge.EVENT_BUS.addListener(CameraViewing::onChangedDimension);
        MinecraftForge.EVENT_BUS.addListener(CameraViewing::onClone);
        MinecraftForge.EVENT_BUS.addListener(CameraViewing::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(PositionZeroItemPolicy::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(StageLightingSettings::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.TickEvent.ServerTickEvent event) -> {
            if (event.phase == net.minecraftforge.event.TickEvent.Phase.END) {
                LimitlessConcertCompat.tick(event.getServer());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.level.LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
                SoundRelayHandler.clearDimension(level.dimension());
                LimitlessConcertCompat.clearDimension(level.dimension());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent event) -> {
            SoundRelayHandler.clearAll();
            LimitlessConcertCompat.clearAll();
        });
        context.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        context.registerConfig(ModConfig.Type.CLIENT, CameraClientConfig.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            TrussBlock.registerEncasing();
            TrussBlock.addValidBlocks();
            // Create skips brittle assembly anchors and treats every block with HANGING as brittle.
            // On cameras that property only selects the housing, including when mounted on a bearing.
            BlockMovementChecks.registerBrittleCheck(state ->
                state.is(ModBlocks.CAMERA.get()) ? CheckResult.FAIL : CheckResult.PASS);
            MovementBehaviour.REGISTRY.register(ModBlocks.MICROPHONE.get(), new MicrophoneMovementBehaviour());
            MovementBehaviour.REGISTRY.register(ModBlocks.SPEAKER.get(), new SpeakerMovementBehaviour());
            MovingInteractionBehaviour.REGISTRY.register(ModBlocks.MONITOR.get(), new MonitorMovingInteractionBehaviour());
            MovingInteractionBehaviour.REGISTRY.register(ModBlocks.SPEAKER.get(), new SpeakerMovingInteractionBehaviour());
        });
        LOGGER.info("Create Shining Stage loaded on Forge 1.20.1");
    }

    private void gatherData(GatherDataEvent event) {
        event.getGenerator().addProvider(event.includeServer(),
            new ShiningStageRecipeProvider(event.getGenerator().getPackOutput()));
        event.getGenerator().addProvider(event.includeClient(),
            new PoleModelProvider(event.getGenerator().getPackOutput(), event.getExistingFileHelper()));
    }
}
