package com.shiningstage.create_shining_stage.twin_stage_light;

import com.mojang.serialization.MapCodec;
import com.shiningstage.create_shining_stage.stage_light.StageLightBlock;

import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;

public class TwinStageLightBlock extends StageLightBlock {
    public static final MapCodec<TwinStageLightBlock> CODEC = simpleCodec(TwinStageLightBlock::new);

    // Bound the tilted lamp heads together, leaving the openings under the yoke and between the feet.
    private static final VoxelShaper GROUND = VoxelShaper.forHorizontal(Shapes.or(
        Block.box(1.5, 2.5, 3.5, 14.5, 11.5, 12.5),
        Block.box(0, 1, 7, 16, 2, 9),
        Block.box(0, 2, 6.5, 1.5, 8.5, 9.5),
        Block.box(14.5, 2, 6.5, 16, 8.5, 9.5),
        Block.box(0, 0, 3, 3, 1, 13),
        Block.box(13, 0, 3, 16, 1, 13)), Direction.NORTH);
    private static final VoxelShaper HANG = VoxelShaper.forHorizontal(Shapes.or(
        Block.box(1.5, 4.5, 3.5, 14.5, 13.5, 12.5),
        Block.box(0, 14, 7, 16, 15, 9),
        Block.box(0, 7.5, 6.5, 1.5, 14, 9.5),
        Block.box(14.5, 7.5, 6.5, 16, 14, 9.5),
        Block.box(3, 15, 5, 13, 16, 11),
        Block.box(4, 13.5, 6, 6, 15, 10),
        Block.box(10, 13.5, 6, 12, 15, 10)), Direction.NORTH);

    public TwinStageLightBlock(Properties properties) {
        super(properties, GROUND, HANG);
    }

    @Override
    protected MapCodec<TwinStageLightBlock> codec() {
        return CODEC;
    }
}
