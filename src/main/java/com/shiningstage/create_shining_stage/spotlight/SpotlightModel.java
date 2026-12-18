package com.shiningstage.create_shining_stage.spotlight;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.registry.ModBlocks;

import com.simibubi.create.foundation.model.BakedQuadHelper;
import com.simibubi.create.foundation.model.ModelSwapper;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;

import org.jetbrains.annotations.Nullable;

/** Both fixtures use the same lens sheet, including the rim behind the glass. */
public final class SpotlightModel extends BakedModelWrapper<BakedModel> {
    private static final ResourceLocation BASE =
        new ResourceLocation(CreateShiningStage.MOD_ID, "block/spotlight");

    private final Map<Integer, Material> lenses;
    private final Map<Variant, List<BakedQuad>> variants = new ConcurrentHashMap<>();

    private SpotlightModel(BakedModel original, Map<Integer, Material> lenses) {
        super(original);
        this.lenses = lenses;
    }

    public static void onModelBake(ModelEvent.ModifyBakingResult event) {
        // Match the RGB already saved by SpotlightBlock, including lights dyed in older worlds.
        Map<Integer, Material> lenses = new HashMap<>();
        for (DyeColor dye : DyeColor.values()) {
            Material material = new Material(TextureAtlas.LOCATION_BLOCKS,
                new ResourceLocation(CreateShiningStage.MOD_ID, "block/spotlight/" + dye.getName()));
            lenses.put(SpotlightBlock.dyeColor(dye), material);
        }

        // Many mount/facing combinations share geometry. Keep each cache local to this resource reload.
        Map<BakedModel, SpotlightModel> wrappers = new IdentityHashMap<>();
        for (SpotlightBlock block : List.of(ModBlocks.SPOTLIGHT.get(), ModBlocks.SPOTLIGHT_BLOCK.get())) {
            ModelSwapper.swapModels(event.getModels(), ModelSwapper.getAllBlockStateModelLocations(block),
                model -> wrappers.computeIfAbsent(model, original -> new SpotlightModel(original, lenses)));
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType renderType) {
        List<BakedQuad> quads = originalModel.getQuads(state, side, random, data, renderType);
        if (quads.isEmpty()) return quads;
        Material lens = lenses.get(data.get(SpotlightBlockEntity.LASER_COLOR));
        if (lens == null) return quads;
        return variants.computeIfAbsent(new Variant(quads, lens.sprite()),
            variant -> variant.quads().stream().map(quad -> retexture(quad, variant.lens())).toList());
    }

    private record Variant(List<BakedQuad> quads, TextureAtlasSprite lens) {}

    private static BakedQuad retexture(BakedQuad quad, TextureAtlasSprite lens) {
        TextureAtlasSprite source = quad.getSprite();
        if (!source.contents().name().equals(BASE)) return quad;

        // Preserve the model's UV rotation, but give renderers the matching sprite as well as its UVs.
        int[] vertices = quad.getVertices().clone();
        for (int i = 0; i < 4; i++) {
            float u = source.getUOffset(BakedQuadHelper.getU(vertices, i));
            float v = source.getVOffset(BakedQuadHelper.getV(vertices, i));
            BakedQuadHelper.setU(vertices, i, lens.getU(u));
            BakedQuadHelper.setV(vertices, i, lens.getV(v));
        }
        return new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), lens,
            quad.isShade(), quad.hasAmbientOcclusion());
    }
}
