package com.shiningstage.create_shining_stage.datagen;

import java.util.concurrent.CompletableFuture;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.registry.ModItems;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.data.recipe.MechanicalCraftingRecipeBuilder;
import com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe;
import com.simibubi.create.content.kinetics.deployer.ManualApplicationRecipe;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.data.recipes.ShapelessRecipeBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.Tags;

/**
 * Recipes for the whole stage set. The hardware items are plated in Create's sturdy sheet: the set
 * is stage equipment, and the sheet keeps the one recipe-shaped tie to Create's progression
 * (obsidian dust, lava, two pressings) instead of competing with its own material ladder. Everything
 * else is the part that particular item is: glass for the lens, a note block for the speaker,
 * amethyst for the microphone capsule, andesite alloy for the framing. Two items are not hardware:
 * the floor marking is paper tape, and the fuel grain is a cardboard tube of metal turnings.
 *
 * <p>Runs under {@code runData}; the output lands in {@code src/generated/resources}. Datagen rather
 * than hand-written JSON because every ingredient is then a compile-checked Create/vanilla constant,
 * and because {@link MechanicalCraftingRecipeBuilder} is the only sane way to author the spotlight's
 * mechanical crafting pattern.
 */
public class ShiningStageRecipeProvider extends RecipeProvider {
    /**
     * Create's own brass sheet tag ({@code c:plates/brass}), the convention its electron tube recipe
     * uses for iron. NeoForge ships no constant for the plate tags Create declares itself.
     */
    private static final TagKey<Item> BRASS_PLATES = commonItemTag("plates/brass");

    /**
     * The metal filings the fuel burns, taken by tag so any mod's copper or zinc nugget does:
     * {@code c:nuggets/*} is what those items declare, and Create's own nuggets are only the two
     * members it ships. Neither has a NeoForge constant — {@code Tags.Items} stops at the metal-free
     * {@code c:nuggets} plus gold and iron — so they are spelled out here like the brass sheet. The
     * cardboard stays Create's item on purpose: no other mod's cardboard is the plate this tube is
     * wound from.
     */
    private static final TagKey<Item> COPPER_NUGGETS = commonItemTag("nuggets/copper");
    private static final TagKey<Item> ZINC_NUGGETS = commonItemTag("nuggets/zinc");

    /** A {@code c:}-namespaced conventional tag; {@code Tags.Items} carries only some of them. */
    private static TagKey<Item> commonItemTag(String path) {
        return ItemTags.create(ResourceLocation.fromNamespaceAndPath("c", path));
    }

    public ShiningStageRecipeProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries);
    }

    @Override
    protected void buildRecipes(RecipeOutput output) {
        spotlight(output);
        spotlightBlock(output);
        fillLight(output);
        singleStageLight(output);
        twinStageLight(output);
        tripod(output);
        pole(output);
        microphone(output);
        speaker(output);
        camera(output);
        monitor(output);
        setTopBox(output);
        truss(output);
        stageCasing(output);
        positionZero(output);
        coldSparkMachine(output);
        coldSparkFuel(output);
    }

    /**
     * A sheet-metal housing around the lens, a brass casing for the body and two electron tubes for the
     * redstone-side control. Mechanical crafting (3x3 crafters) rather than a crafting table: the set's
     * flagship is the one item worth the Create-specific gate, and it keeps the pattern readable.
     */
    private void spotlight(RecipeOutput output) {
        MechanicalCraftingRecipeBuilder.shapedRecipe(ModBlocks.SPOTLIGHT_ITEM.get())
            .key('S', AllItems.STURDY_SHEET)
            .key('G', Items.GLASS)
            .key('T', AllItems.ELECTRON_TUBE)
            .key('C', AllBlocks.BRASS_CASING)
            .patternLine(" S ")
            .patternLine("SGS")
            .patternLine("TCT")
            .build(output, id("mechanical_crafting/spotlight"));
    }

    /** Stage-cased version of the spotlight, using the same lens and redstone-control layout. */
    private void spotlightBlock(RecipeOutput output) {
        MechanicalCraftingRecipeBuilder.shapedRecipe(ModBlocks.SPOTLIGHT_BLOCK_ITEM.get())
            .key('S', AllItems.STURDY_SHEET)
            .key('G', Items.GLASS)
            .key('T', AllItems.ELECTRON_TUBE)
            .key('C', ModBlocks.STAGE_CASING_ITEM.get())
            .patternLine(" S ")
            .patternLine("SGS")
            .patternLine("TCT")
            .build(output, id("mechanical_crafting/spotlight_block"));
    }

    /** Glass and electron tubes make the lamp face; sturdy sheets and andesite alloy form its support. */
    private void fillLight(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.FILL_LIGHT_ITEM.get())
            .define('S', AllItems.STURDY_SHEET)
            .define('G', Items.GLASS)
            .define('T', AllItems.ELECTRON_TUBE)
            .define('A', AllItems.ANDESITE_ALLOY)
            .pattern("SGS")
            .pattern("STS")
            .pattern(" A ")
            .unlockedBy("has_sturdy_sheet", has(AllItems.STURDY_SHEET))
            .save(output, id("crafting/fill_light"));
    }

    private void singleStageLight(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.SINGLE_STAGE_LIGHT_ITEM.get())
            .define('G', Items.GLASS)
            .define('T', AllItems.ELECTRON_TUBE)
            .define('C', ModBlocks.STAGE_CASING_ITEM.get())
            .pattern("G")
            .pattern("T")
            .pattern("C")
            .unlockedBy("has_stage_casing", has(ModBlocks.STAGE_CASING_ITEM.get()))
            .unlockedBy("has_electron_tube", has(AllItems.ELECTRON_TUBE))
            .save(output, id("crafting/single_stage_light"));
    }

    /** Two lamp faces joined by the stage casing for a paired decorative fixture. */
    private void twinStageLight(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.TWIN_STAGE_LIGHT_ITEM.get())
            .define('G', Items.GLASS)
            .define('T', AllItems.ELECTRON_TUBE)
            .define('C', ModBlocks.STAGE_CASING_ITEM.get())
            .pattern("G G")
            .pattern("TCT")
            .unlockedBy("has_stage_casing", has(ModBlocks.STAGE_CASING_ITEM.get()))
            .unlockedBy("has_electron_tube", has(AllItems.ELECTRON_TUBE))
            .save(output, id("crafting/twin_stage_light"));
    }

    /** Three sheets for the legs and plate, andesite alloy for the joint. Two per craft: a spotlight stands on a stack. */
    private void tripod(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.TRIPOD_ITEM.get(), 2)
            .define('S', AllItems.STURDY_SHEET)
            .define('A', AllItems.ANDESITE_ALLOY)
            .pattern(" S ")
            .pattern("SAS")
            .unlockedBy("has_sturdy_sheet", has(AllItems.STURDY_SHEET))
            .save(output, id("crafting/tripod"));
    }

    /** Vertical tripod rods are made from two sturdy-sheet ends and an andesite-alloy core. */
    private void pole(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.BUILDING_BLOCKS, ModBlocks.POLE_ITEM.get(), 12)
            .define('S', AllItems.STURDY_SHEET)
            .define('A', AllItems.ANDESITE_ALLOY)
            .pattern("S")
            .pattern("A")
            .pattern("S")
            .unlockedBy("has_sturdy_sheet", has(AllItems.STURDY_SHEET))
            .save(output, id("crafting/pole"));
    }

    /**
     * Amethyst capsule on a brass boom, tube preamp in a sheet-metal body. No stand of its own: the
     * microphone only places on a tripod (MicrophoneBlock.getStateForPlacement), so the tripod is the
     * stand's recipe.
     */
    private void microphone(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.MICROPHONE_ITEM.get())
            .define('A', Tags.Items.GEMS_AMETHYST)
            .define('S', AllItems.STURDY_SHEET)
            .define('B', BRASS_PLATES)
            .define('E', AllItems.ELECTRON_TUBE)
            .pattern(" A ")
            .pattern("SBS")
            .pattern(" E ")
            .unlockedBy("has_sturdy_sheet", has(AllItems.STURDY_SHEET))
            .unlockedBy("has_amethyst", has(Tags.Items.GEMS_AMETHYST))
            .save(output, id("crafting/microphone"));
    }

    /** Note block driver in a sheet-metal cabinet, tube amp on top, stage casing as the base. */
    private void speaker(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.SPEAKER_ITEM.get())
            .define('S', AllItems.STURDY_SHEET)
            .define('E', AllItems.ELECTRON_TUBE)
            .define('N', Items.NOTE_BLOCK)
            .define('C', ModBlocks.STAGE_CASING_ITEM.get())
            .pattern("SES")
            .pattern(" N ")
            .pattern(" C ")
            .unlockedBy("has_sturdy_sheet", has(AllItems.STURDY_SHEET))
            .unlockedBy("has_note_block", has(Items.NOTE_BLOCK))
            .save(output, id("crafting/speaker"));
    }

    /** The spyglass lens and electron tube sit at opposite ends of the camera body. */
    private void camera(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.CAMERA_ITEM.get())
            .define('S', AllItems.STURDY_SHEET)
            .define('L', Items.SPYGLASS)
            .define('T', AllItems.ELECTRON_TUBE)
            .define('C', ModBlocks.STAGE_CASING_ITEM.get())
            .pattern(" S ")
            .pattern("LCT")
            .pattern(" S ")
            .unlockedBy("has_stage_casing", has(ModBlocks.STAGE_CASING_ITEM.get()))
            .unlockedBy("has_electron_tube", has(AllItems.ELECTRON_TUBE))
            .save(output, id("crafting/camera"));
    }

    /** One batch supplies all four panels of a 2x2 screen. */
    private void monitor(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.MONITOR_ITEM.get(), 4)
            .define('S', AllItems.STURDY_SHEET)
            .define('G', Items.GLASS)
            .define('T', AllItems.ELECTRON_TUBE)
            .define('C', ModBlocks.STAGE_CASING_ITEM.get())
            .pattern("GGG")
            .pattern("STS")
            .pattern(" C ")
            .unlockedBy("has_stage_casing", has(ModBlocks.STAGE_CASING_ITEM.get()))
            .unlockedBy("has_electron_tube", has(AllItems.ELECTRON_TUBE))
            .save(output, id("crafting/monitor"));
    }

    private void setTopBox(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.SET_TOP_BOX_ITEM.get())
            .define('I', Items.IRON_NUGGET)
            .define('S', AllItems.STURDY_SHEET)
            .define('T', AllItems.ELECTRON_TUBE)
            .define('C', ModBlocks.STAGE_CASING_ITEM.get())
            .pattern("I I")
            .pattern("STS")
            .pattern(" C ")
            .unlockedBy("has_stage_casing", has(ModBlocks.STAGE_CASING_ITEM.get()))
            .unlockedBy("has_electron_tube", has(AllItems.ELECTRON_TUBE))
            .save(output, id("crafting/set_top_box"));
    }

    /** Framing gets built in walls, so it comes four at a time; andesite alloy is the lattice, sheets the plates. */
    private void truss(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.BUILDING_BLOCKS, ModBlocks.TRUSS_ITEM.get(), 4)
            .define('S', AllItems.STURDY_SHEET)
            .define('A', AllItems.ANDESITE_ALLOY)
            .pattern("SAS")
            .unlockedBy("has_sturdy_sheet", has(AllItems.STURDY_SHEET))
            .save(output, id("crafting/truss"));
    }

    /** Create-style casing application: players and deployers share these recipes. */
    private void stageCasing(RecipeOutput output) {
        new ItemApplicationRecipe.Builder<>(ManualApplicationRecipe::new, id("stage_casing_from_log"))
            .require(Tags.Items.STRIPPED_LOGS)
            .require(AllItems.STURDY_SHEET)
            .output(ModBlocks.STAGE_CASING.get())
            .build(output);
        new ItemApplicationRecipe.Builder<>(ManualApplicationRecipe::new, id("stage_casing_from_wood"))
            .require(Tags.Items.STRIPPED_WOODS)
            .require(AllItems.STURDY_SHEET)
            .output(ModBlocks.STAGE_CASING.get())
            .build(output);
    }

    /** Paper tape with a painted stripe: the marking is a decal, not a structure, so it costs no sheeting. */
    private void positionZero(RecipeOutput output) {
        ShapelessRecipeBuilder.shapeless(RecipeCategory.BUILDING_BLOCKS, ModBlocks.POSITION_ZERO_ITEM.get(), 2)
            .requires(Items.PAPER)
            .requires(Items.PINK_DYE)
            .unlockedBy("has_paper", has(Items.PAPER))
            .save(output, id("crafting/position_zero"));
    }

    /**
     * Stage casing around an electron tube ignition circuit, andesite alloy for the nozzle ring.
     * Mechanical crafting like the spotlight: the two stage machines are the set's flagship items, and
     * the 3x3 pattern is what keeps the cabinet readable.
     */
    private void coldSparkMachine(RecipeOutput output) {
        MechanicalCraftingRecipeBuilder.shapedRecipe(ModBlocks.COLD_SPARK_MACHINE_ITEM.get())
            .key('S', AllItems.STURDY_SHEET)
            .key('T', AllItems.ELECTRON_TUBE)
            .key('A', AllItems.ANDESITE_ALLOY)
            .key('C', ModBlocks.STAGE_CASING_ITEM.get())
            .patternLine(" A ")
            .patternLine("SCS")
            .patternLine("STS")
            .build(output, id("mechanical_crafting/cold_spark_machine"));
    }

    /**
     * A cardboard tube packed with metal filings: gunpowder carries the charge, and the zinc and
     * copper turnings are what burn as white sparks instead of flame. The filings are tagged rather
     * than named, so a copper or zinc nugget from any mod is accepted.
     */
    private void coldSparkFuel(RecipeOutput output) {
        ShapelessRecipeBuilder.shapeless(RecipeCategory.MISC, ModItems.COLD_SPARK_FUEL.get(), 4)
            .requires(AllItems.CARDBOARD)
            .requires(ZINC_NUGGETS)
            .requires(COPPER_NUGGETS)
            .requires(Items.GUNPOWDER)
            .unlockedBy("has_cardboard", has(AllItems.CARDBOARD))
            .unlockedBy("has_gunpowder", has(Items.GUNPOWDER))
            .save(output, id("crafting/cold_spark_fuel"));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CreateShiningStage.MOD_ID, path);
    }
}
