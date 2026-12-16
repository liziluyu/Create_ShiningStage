package com.shiningstage.create_shining_stage.stage_light;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.simibubi.create.foundation.model.BakedQuadHelper;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

/** The 6x6 and 4x4 lenses use separate artwork with the same dye layout. */
public final class StageLightModel extends BakedModelWrapper<BakedModel> {
    private static final ResourceLocation SINGLE_BULBS =
        ResourceLocation.fromNamespaceAndPath(CreateShiningStage.MOD_ID, "block/single_stage_light_bulbs");
    private static final ResourceLocation TWIN_BULBS =
        ResourceLocation.fromNamespaceAndPath(CreateShiningStage.MOD_ID, "block/twin_stage_light_bulbs");
    private final List<BakedQuad> faces;

    public static void onModelBake(ModelEvent.ModifyBakingResult event) {
        bakeColors(event, ModBlocks.SINGLE_STAGE_LIGHT.get());
        bakeColors(event, ModBlocks.TWIN_STAGE_LIGHT.get());
    }

    private static void bakeColors(ModelEvent.ModifyBakingResult event, StageLightBlock block) {
        // POWERED can change independently of LIT. Reuse the same faces for identical models.
        Map<BakedModel, StageLightModel[]> variants = new IdentityHashMap<>();
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            int color = state.getValue(StageLightBlock.COLOR);
            if (color == StageLightBlock.UNDYED) continue;
            event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state), (id, model) -> {
                StageLightModel[] colors = variants.computeIfAbsent(model, key -> new StageLightModel[StageLightBlock.UNDYED]);
                if (colors[color] == null) colors[color] = new StageLightModel(model, state, color);
                return colors[color];
            });
        }
    }

    private StageLightModel(BakedModel original, BlockState state, int color) {
        super(original);
        // Each cell contains both off and on. The JSON points at the warm pair in row 5.
        float du = (color % 4) / 4f;
        float dv = (color / 4 - 4) / 5f;
        faces = original.getQuads(state, null, RandomSource.create(0), ModelData.EMPTY, null).stream()
            .map(quad -> shiftBulb(quad, du, dv)).toList();
    }

    private static BakedQuad shiftBulb(BakedQuad quad, float du, float dv) {
        TextureAtlasSprite sprite = quad.getSprite();
        ResourceLocation texture = sprite.contents().name();
        if (!SINGLE_BULBS.equals(texture) && !TWIN_BULBS.equals(texture)) return quad;

        int[] vertices = quad.getVertices().clone();
        float u = du * (sprite.getU1() - sprite.getU0());
        float v = dv * (sprite.getV1() - sprite.getV0());
        for (int i = 0; i < 4; i++) {
            BakedQuadHelper.setU(vertices, i, BakedQuadHelper.getU(vertices, i) + u);
            BakedQuadHelper.setV(vertices, i, BakedQuadHelper.getV(vertices, i) + v);
        }
        return new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), sprite,
            quad.isShade(), quad.hasAmbientOcclusion());
    }

    // Bulbs are never culled against adjacent blocks. Keep directional faces on the original model.
    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType renderType) {
        return side == null ? faces : originalModel.getQuads(state, side, random, data, renderType);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random) {
        return side == null ? faces : originalModel.getQuads(state, side, random);
    }
}
