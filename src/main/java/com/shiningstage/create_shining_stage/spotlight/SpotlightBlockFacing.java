package com.shiningstage.create_shining_stage.spotlight;

import com.mojang.serialization.MapCodec;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/** Enclosed spotlight housing with only its six beam directions as block states. */
public class SpotlightBlockFacing extends SpotlightBlock {
    public static final MapCodec<SpotlightBlockFacing> CODEC = simpleCodec(SpotlightBlockFacing::new);

    public SpotlightBlockFacing(Properties properties) {
        super(properties, true);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    protected MapCodec<? extends DirectionalBlock> codec() {
        return CODEC;
    }
}
