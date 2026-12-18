package com.shiningstage.create_shining_stage.registry;

import java.util.function.Supplier;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.camera.CameraBlock;
import com.shiningstage.create_shining_stage.camera.CameraBlockItem;
import com.shiningstage.create_shining_stage.cold_spark_machine.ColdSparkMachineBlock;
import com.shiningstage.create_shining_stage.fill_light.FillLightBlock;
import com.shiningstage.create_shining_stage.microphone.MicrophoneBlock;
import com.shiningstage.create_shining_stage.monitor.MonitorBlock;
import com.shiningstage.create_shining_stage.pole.PoleBlock;
import com.shiningstage.create_shining_stage.position_zero.PositionZeroBlock;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlock;
import com.shiningstage.create_shining_stage.single_stage_light.SingleStageLightBlock;
import com.shiningstage.create_shining_stage.speaker.SpeakerBlock;
import com.shiningstage.create_shining_stage.spotlight.SpotlightBlock;
import com.shiningstage.create_shining_stage.spotlight.SpotlightBlockFacing;
import com.shiningstage.create_shining_stage.stage_casing.StageCasingBlock;
import com.shiningstage.create_shining_stage.tripod.TripodBlock;
import com.shiningstage.create_shining_stage.truss.TrussBlock;
import com.shiningstage.create_shining_stage.truss.TrussBlockItem;
import com.shiningstage.create_shining_stage.twin_stage_light.TwinStageLightBlock;

import com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedCogwheelBlock;
import com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedShaftBlock;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import net.minecraftforge.registries.DeferredRegister;

public class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
        DeferredRegister.create(Registries.BLOCK, CreateShiningStage.MOD_ID);
    public static final DeferredRegister<Item> ITEMS =
        DeferredRegister.create(Registries.ITEM, CreateShiningStage.MOD_ID);

    public static final Supplier<SpotlightBlock> SPOTLIGHT =
        BLOCKS.register("spotlight", () -> new SpotlightBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            .noOcclusion()));

    public static final Supplier<BlockItem> SPOTLIGHT_ITEM =
        ITEMS.register("spotlight", () -> new BlockItem(SPOTLIGHT.get(), new Item.Properties()));

    public static final Supplier<SpotlightBlock> SPOTLIGHT_BLOCK =
        BLOCKS.register("spotlight_block", () -> new SpotlightBlockFacing(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            .noOcclusion()));

    public static final Supplier<BlockItem> SPOTLIGHT_BLOCK_ITEM =
        ITEMS.register("spotlight_block", () -> new BlockItem(SPOTLIGHT_BLOCK.get(), new Item.Properties()));

    public static final Supplier<FillLightBlock> FILL_LIGHT =
        BLOCKS.register("fill_light", () -> new FillLightBlock(BlockBehaviour.Properties.of()
            .strength(3.5f).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<BlockItem> FILL_LIGHT_ITEM =
        ITEMS.register("fill_light", () -> new BlockItem(FILL_LIGHT.get(), new Item.Properties()));

    public static final Supplier<SingleStageLightBlock> SINGLE_STAGE_LIGHT =
        BLOCKS.register("single_stage_light", () -> new SingleStageLightBlock(BlockBehaviour.Properties.of()
            .strength(3.5f).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<BlockItem> SINGLE_STAGE_LIGHT_ITEM =
        ITEMS.register("single_stage_light", () -> new BlockItem(SINGLE_STAGE_LIGHT.get(), new Item.Properties()));

    public static final Supplier<TwinStageLightBlock> TWIN_STAGE_LIGHT =
        BLOCKS.register("twin_stage_light", () -> new TwinStageLightBlock(BlockBehaviour.Properties.of()
            .strength(3.5f).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<BlockItem> TWIN_STAGE_LIGHT_ITEM =
        ITEMS.register("twin_stage_light", () -> new BlockItem(TWIN_STAGE_LIGHT.get(), new Item.Properties()));

    public static final Supplier<TripodBlock> TRIPOD =
        BLOCKS.register("tripod", () -> new TripodBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            .noOcclusion()));

    public static final Supplier<BlockItem> TRIPOD_ITEM =
        ITEMS.register("tripod", () -> new BlockItem(TRIPOD.get(), new Item.Properties()));

    public static final Supplier<PoleBlock> POLE =
        BLOCKS.register("pole", () -> new PoleBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            .noOcclusion()));

    public static final Supplier<BlockItem> POLE_ITEM =
        ITEMS.register("pole", () -> new BlockItem(POLE.get(), new Item.Properties()));

    public static final Supplier<MicrophoneBlock> MICROPHONE =
        BLOCKS.register("microphone", () -> new MicrophoneBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            // The tripod-mount model is not a full cube; occluding would cut see-through gaps in neighbors.
            .noOcclusion()));

    public static final Supplier<BlockItem> MICROPHONE_ITEM =
        ITEMS.register("microphone", () -> new BlockItem(MICROPHONE.get(), new Item.Properties()));

    public static final Supplier<SpeakerBlock> SPEAKER =
        BLOCKS.register("speaker", () -> new SpeakerBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.WOOD)
            .noOcclusion()));

    public static final Supplier<BlockItem> SPEAKER_ITEM =
        ITEMS.register("speaker", () -> new BlockItem(SPEAKER.get(), new Item.Properties()));

    public static final Supplier<CameraBlock> CAMERA =
        BLOCKS.register("camera", () -> new CameraBlock(BlockBehaviour.Properties.of()
            .strength(3.5f).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<BlockItem> CAMERA_ITEM =
        ITEMS.register("camera", () -> new CameraBlockItem(CAMERA.get(), new Item.Properties()));

    public static final Supplier<MonitorBlock> MONITOR =
        BLOCKS.register("monitor", () -> new MonitorBlock(BlockBehaviour.Properties.of()
            .strength(3.5f).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<BlockItem> MONITOR_ITEM =
        ITEMS.register("monitor", () -> new BlockItem(MONITOR.get(), new Item.Properties()));

    public static final Supplier<SetTopBoxBlock> SET_TOP_BOX =
        BLOCKS.register("set_top_box", () -> new SetTopBoxBlock(BlockBehaviour.Properties.of()
            .strength(3.5f).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<BlockItem> SET_TOP_BOX_ITEM =
        ITEMS.register("set_top_box", () -> new CameraBlockItem(SET_TOP_BOX.get(), new Item.Properties()));

    public static final Supplier<TrussBlock> TRUSS =
        BLOCKS.register("truss", () -> new TrussBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            .noOcclusion()));

    public static final Supplier<BlockItem> TRUSS_ITEM =
        ITEMS.register("truss", () -> new TrussBlockItem(TRUSS.get(), new Item.Properties(), ModItems.TRUSS_FACADE));

    public static final Supplier<StageCasingBlock> STAGE_CASING =
        BLOCKS.register("stage_casing", () -> new StageCasingBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)));

    public static final Supplier<BlockItem> STAGE_CASING_ITEM =
        ITEMS.register("stage_casing", () -> new BlockItem(STAGE_CASING.get(), new Item.Properties()));

    // The truss as a casing: Create's own encased-shaft / encased-cogwheel blocks, told that the
    // casing they wear is this mod's truss. Nothing is subclassed - those blocks already do the
    // whole job through EncasedBlock#getCasing() (the casing item recognized by right-click, the
    // pick-block stack, the sneak-wrench unwrap back into the bare part), so all this mod supplies
    // is the block and its texture. See TrussBlock for the two registries that make the pairing
    // real: Create's EncasingRegistry (so right-clicking a shaft/cogwheel with a truss encases it)
    // and the Forge valid-block accessor for the block entity types shared with Create.
    private static BlockBehaviour.Properties trussCasingProperties() {
        return BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            .noOcclusion();
    }

    public static final Supplier<EncasedShaftBlock> TRUSS_ENCASED_SHAFT =
        BLOCKS.register("truss_encased_shaft", () -> new EncasedShaftBlock(trussCasingProperties(), TRUSS::get));

    public static final Supplier<BlockItem> TRUSS_ENCASED_SHAFT_ITEM =
        ITEMS.register("truss_encased_shaft", () -> new BlockItem(TRUSS_ENCASED_SHAFT.get(), new Item.Properties()));

    public static final Supplier<EncasedCogwheelBlock> TRUSS_ENCASED_COGWHEEL =
        BLOCKS.register("truss_encased_cogwheel",
            () -> new EncasedCogwheelBlock(trussCasingProperties(), false, TRUSS::get));

    public static final Supplier<BlockItem> TRUSS_ENCASED_COGWHEEL_ITEM =
        ITEMS.register("truss_encased_cogwheel", () -> new BlockItem(TRUSS_ENCASED_COGWHEEL.get(), new Item.Properties()));

    public static final Supplier<EncasedCogwheelBlock> TRUSS_ENCASED_LARGE_COGWHEEL =
        BLOCKS.register("truss_encased_large_cogwheel",
            () -> new EncasedCogwheelBlock(trussCasingProperties(), true, TRUSS::get));

    public static final Supplier<BlockItem> TRUSS_ENCASED_LARGE_COGWHEEL_ITEM =
        ITEMS.register("truss_encased_large_cogwheel",
            () -> new BlockItem(TRUSS_ENCASED_LARGE_COGWHEEL.get(), new Item.Properties()));

    public static final Supplier<ColdSparkMachineBlock> COLD_SPARK_MACHINE =
        BLOCKS.register("cold_spark_machine", () -> new ColdSparkMachineBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)));

    public static final Supplier<BlockItem> COLD_SPARK_MACHINE_ITEM =
        ITEMS.register("cold_spark_machine", () -> new BlockItem(COLD_SPARK_MACHINE.get(), new Item.Properties()));

    public static final Supplier<PositionZeroBlock> POSITION_ZERO =
        BLOCKS.register("position_zero", () -> new PositionZeroBlock(BlockBehaviour.Properties.of()
            .strength(3.5f)
            .sound(SoundType.METAL)
            // vanilla's spelling. Also clears canOcclude, so noOcclusion() on top is redundant.
            .noCollission()));

    public static final Supplier<BlockItem> POSITION_ZERO_ITEM =
        ITEMS.register("position_zero", () -> new BlockItem(POSITION_ZERO.get(), new Item.Properties()));
}
