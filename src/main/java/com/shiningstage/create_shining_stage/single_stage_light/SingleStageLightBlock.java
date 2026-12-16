package com.shiningstage.create_shining_stage.single_stage_light;

import com.mojang.serialization.MapCodec;
import com.shiningstage.create_shining_stage.stage_light.StageLightBlock;

import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;

public class SingleStageLightBlock extends StageLightBlock {
    public static final MapCodec<SingleStageLightBlock> CODEC = simpleCodec(SingleStageLightBlock::new);

    // The 45-degree lamp head sits inside a narrower yoke on both mounts.
    private static final VoxelShaper GROUND = VoxelShaper.forHorizontal(Shapes.or(
        Block.box(4, 3, 2.25, 12, 13.75, 13),
        Block.box(3, 1, 7, 13, 2, 9),
        Block.box(3, 2, 6.5, 4.5, 9.5, 9.5),
        Block.box(11.5, 2, 6.5, 13, 9.5, 9.5),
        Block.box(2.5, 0, 3, 5.5, 1, 13),
        Block.box(10.5, 0, 3, 13.5, 1, 13)), Direction.NORTH);
    private static final VoxelShaper HANG = VoxelShaper.forHorizontal(Shapes.or(
        Block.box(4, 2.25, 2.25, 12, 13, 13),
        Block.box(3, 14, 7, 13, 15, 9),
        Block.box(3, 6.5, 6.5, 4.5, 14, 9.5),
        Block.box(11.5, 6.5, 6.5, 13, 14, 9.5),
        Block.box(3, 15, 5, 13, 16, 11),
        Block.box(4, 13.5, 6, 6, 15, 10),
        Block.box(10, 13.5, 6, 12, 15, 10)), Direction.NORTH);

    public SingleStageLightBlock(Properties properties) {
        super(properties, GROUND, HANG);
    }

    @Override
    protected MapCodec<SingleStageLightBlock> codec() {
        return CODEC;
    }
}
