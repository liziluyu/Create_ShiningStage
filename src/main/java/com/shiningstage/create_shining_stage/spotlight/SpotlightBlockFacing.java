package com.shiningstage.create_shining_stage.spotlight;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/** Enclosed six-way spotlight with facing-only state. */
public class SpotlightBlockFacing extends SpotlightBlock {
    public SpotlightBlockFacing(Properties properties) {
        super(properties, true);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }
}
