package com.shiningstage.create_shining_stage.registry;

import java.util.function.Supplier;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.camera.CameraBlockEntity;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlockEntity;
import com.shiningstage.create_shining_stage.cold_spark_machine.ColdSparkMachineBlockEntity;
import com.shiningstage.create_shining_stage.fill_light.FillLightBlockEntity;
import com.shiningstage.create_shining_stage.microphone.MicrophoneBlockEntity;
import com.shiningstage.create_shining_stage.monitor.MonitorBlockEntity;
import com.shiningstage.create_shining_stage.position_zero.PositionZeroBlockEntity;
import com.shiningstage.create_shining_stage.speaker.SpeakerBlockEntity;
import com.shiningstage.create_shining_stage.spotlight.SpotlightBlockEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlockEntityTypes {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateShiningStage.MOD_ID);

    public static final Supplier<BlockEntityType<SetTopBoxBlockEntity>> SET_TOP_BOX =
        BLOCK_ENTITIES.register("set_top_box",
            () -> BlockEntityType.Builder.of(SetTopBoxBlockEntity::new, ModBlocks.SET_TOP_BOX.get()).build(null));

    public static final Supplier<BlockEntityType<SpotlightBlockEntity>> SPOTLIGHT =
        BLOCK_ENTITIES.register("spotlight",
            () -> BlockEntityType.Builder.of(SpotlightBlockEntity::new,
                ModBlocks.SPOTLIGHT.get(), ModBlocks.SPOTLIGHT_BLOCK.get()).build(null));

    public static final Supplier<BlockEntityType<FillLightBlockEntity>> FILL_LIGHT =
        BLOCK_ENTITIES.register("fill_light",
            () -> BlockEntityType.Builder.of(FillLightBlockEntity::new, ModBlocks.FILL_LIGHT.get()).build(null));

    public static final Supplier<BlockEntityType<MicrophoneBlockEntity>> MICROPHONE =
        BLOCK_ENTITIES.register("microphone",
            () -> BlockEntityType.Builder.of(MicrophoneBlockEntity::new, ModBlocks.MICROPHONE.get()).build(null));

    public static final Supplier<BlockEntityType<SpeakerBlockEntity>> SPEAKER =
        BLOCK_ENTITIES.register("speaker",
            () -> BlockEntityType.Builder.of(SpeakerBlockEntity::new, ModBlocks.SPEAKER.get()).build(null));

    public static final Supplier<BlockEntityType<MonitorBlockEntity>> MONITOR =
        BLOCK_ENTITIES.register("monitor",
            () -> BlockEntityType.Builder.of(MonitorBlockEntity::new, ModBlocks.MONITOR.get()).build(null));

    public static final Supplier<BlockEntityType<CameraBlockEntity>> CAMERA =
        BLOCK_ENTITIES.register("camera",
            () -> BlockEntityType.Builder.of(CameraBlockEntity::new, ModBlocks.CAMERA.get()).build(null));

    public static final Supplier<BlockEntityType<ColdSparkMachineBlockEntity>> COLD_SPARK_MACHINE =
        BLOCK_ENTITIES.register("cold_spark_machine",
            () -> BlockEntityType.Builder
                .of(ColdSparkMachineBlockEntity::new, ModBlocks.COLD_SPARK_MACHINE.get())
                .build(null));

    public static final Supplier<BlockEntityType<PositionZeroBlockEntity>> POSITION_ZERO =
        BLOCK_ENTITIES.register("position_zero",
            () -> BlockEntityType.Builder.of(PositionZeroBlockEntity::new, ModBlocks.POSITION_ZERO.get()).build(null));
}
