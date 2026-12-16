package com.shiningstage.create_shining_stage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.shiningstage.create_shining_stage.camera.CameraBlock;
import com.shiningstage.create_shining_stage.camera.CameraEntityTracking;
import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.set_top_box.VideoNetwork;
import com.shiningstage.create_shining_stage.set_top_box.SpeakerRoutes;
import com.shiningstage.create_shining_stage.cold_spark_machine.ColdSparkMachineBlockEntity;
import com.shiningstage.create_shining_stage.datagen.ShiningStageRecipeProvider;
import com.shiningstage.create_shining_stage.lighting.LegacyStageLightCleanup;
import com.shiningstage.create_shining_stage.lighting.StageLightingSettings;
import com.shiningstage.create_shining_stage.microphone.MicrophoneMovementBehaviour;
import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.monitor.MonitorMovingInteractionBehaviour;
import com.shiningstage.create_shining_stage.monitor.MonitorTopologyLifecycle;
import com.shiningstage.create_shining_stage.pole.PoleModelProvider;
import com.shiningstage.create_shining_stage.position_zero.PositionZeroItemPolicy;
import com.shiningstage.create_shining_stage.redstone.StageRedstoneNetwork;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.registry.ModCreativeTabs;
import com.shiningstage.create_shining_stage.registry.ModDataComponents;
import com.shiningstage.create_shining_stage.registry.ModItems;
import com.shiningstage.create_shining_stage.registry.ModMenuTypes;
import com.shiningstage.create_shining_stage.sound.SoundRelayHandler;
import com.shiningstage.create_shining_stage.speaker.SpeakerMovementBehaviour;
import com.shiningstage.create_shining_stage.speaker.SpeakerMovingInteractionBehaviour;
import com.shiningstage.create_shining_stage.truss.TrussBlock;

import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.data.event.GatherDataEvent;

@Mod(CreateShiningStage.MOD_ID)
public class CreateShiningStage {
    public static final String MOD_ID = "create_shining_stage";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public CreateShiningStage(IEventBus modEventBus, ModContainer modContainer) {
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlocks.ITEMS.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModBlockEntityTypes.BLOCK_ENTITIES.register(modEventBus);
        ModMenuTypes.MENU_TYPES.register(modEventBus);
        ModCreativeTabs.CREATIVE_TABS.register(modEventBus);
        ModDataComponents.COMPONENTS.register(modEventBus);

        modEventBus.addListener(ColdSparkMachineBlockEntity::registerCapabilities);
        modEventBus.addListener(TrussBlock::registerEncasing);
        modEventBus.addListener(TrussBlock::addValidBlocks);
        modEventBus.addListener(PositionZeroItemPolicy::registerPayloads);
        modEventBus.addListener(PositionZeroItemPolicy::onConfigLoading);
        modEventBus.addListener(PositionZeroItemPolicy::onConfigReloading);
        modEventBus.addListener(StageLightingSettings::registerPayloads);
        modEventBus.addListener(StageLightingSettings::onConfigLoading);
        modEventBus.addListener(StageLightingSettings::onConfigReloading);
        modEventBus.addListener(MonitorBinding::registerPayloads);
        modEventBus.addListener(CameraViewing::registerPayloads);
        modEventBus.addListener(VideoNetwork::registerPayloads);
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::gatherData);
        NeoForge.EVENT_BUS.addListener(SoundRelayHandler::onAtPosition);
        NeoForge.EVENT_BUS.addListener(SoundRelayHandler::onAtEntity);
        NeoForge.EVENT_BUS.addListener(StageRedstoneNetwork::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(StageRedstoneNetwork::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(StageRedstoneNetwork::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(StageRedstoneNetwork::onLevelTick);
        NeoForge.EVENT_BUS.addListener(SpeakerRoutes::publish);
        NeoForge.EVENT_BUS.addListener(MonitorTopologyLifecycle::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(MonitorTopologyLifecycle::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(MonitorTopologyLifecycle::onLevelTick);
        NeoForge.EVENT_BUS.addListener(ContraptionEndpointIndex::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(ContraptionEndpointIndex::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(LegacyStageLightCleanup::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(LegacyStageLightCleanup::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(LegacyStageLightCleanup::onLevelTick);
        NeoForge.EVENT_BUS.addListener(PositionZeroItemPolicy::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(StageLightingSettings::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, CameraBlock::validatePlacement);
        NeoForge.EVENT_BUS.addListener(CameraEntityTracking::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(CameraViewing::onServerTick);
        NeoForge.EVENT_BUS.addListener(CameraViewing::onLogout);
        NeoForge.EVENT_BUS.addListener(CameraViewing::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(CameraViewing::onClone);
        NeoForge.EVENT_BUS.addListener(CameraViewing::onServerStopping);
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            // Create and Aeronautics skip brittle assembly roots. A camera survives without
            // support, so keep HANGING's attachment direction but opt out of its brittle default.
            BlockMovementChecks.registerBrittleCheck(state ->
                state.getBlock() instanceof CameraBlock ? CheckResult.FAIL : CheckResult.PASS);

            // Contraption actors: a mounted microphone or speaker keeps relaying while its structure
            // moves, with no block entity and no redstone involved (see SoundRelayHandler).
            MovementBehaviour.REGISTRY.register(ModBlocks.MICROPHONE.get(), new MicrophoneMovementBehaviour());
            MovementBehaviour.REGISTRY.register(ModBlocks.SPEAKER.get(), new SpeakerMovementBehaviour());
            MovingInteractionBehaviour.REGISTRY.register(ModBlocks.MONITOR.get(), new MonitorMovingInteractionBehaviour());
            MovingInteractionBehaviour.REGISTRY.register(ModBlocks.SPEAKER.get(), new SpeakerMovingInteractionBehaviour());
        });
        LOGGER.info("Create Shining Stage loaded");
    }

    // runData only: recipes are generated into src/generated/resources, which build.gradle puts on the
    // resource path, so the generated files are what ships.
    private void gatherData(final GatherDataEvent event) {
        event.getGenerator().addProvider(event.includeServer(),
            new ShiningStageRecipeProvider(event.getGenerator().getPackOutput(), event.getLookupProvider()));
        event.getGenerator().addProvider(event.includeClient(),
            new PoleModelProvider(event.getGenerator().getPackOutput(), event.getExistingFileHelper()));
    }
}
