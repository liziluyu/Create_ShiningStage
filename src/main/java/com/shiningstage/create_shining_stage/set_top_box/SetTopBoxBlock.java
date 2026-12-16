package com.shiningstage.create_shining_stage.set_top_box;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class SetTopBoxBlock extends HorizontalDirectionalBlock implements IWrenchable {
    public static final MapCodec<SetTopBoxBlock> CODEC = simpleCodec(SetTopBoxBlock::new);

    // Step the two angled antennas separately so the space above the lid stays open.
    private static final VoxelShaper SHAPE = VoxelShaper.forHorizontal(Shapes.or(
        Block.box(1, 1, 3, 15, 6, 12),
        Block.box(2, 0, 4, 4, 1, 6),
        Block.box(12, 0, 4, 14, 1, 6),
        Block.box(2, 0, 9, 4, 1, 11),
        Block.box(12, 0, 9, 14, 1, 11),
        Block.box(3, 3, 12, 5, 5, 14),
        Block.box(11, 3, 12, 13, 5, 14),
        Block.box(2, 5, 12.5, 4, 7.5, 13.5),
        Block.box(1, 7.5, 12.5, 3, 10, 13.5),
        Block.box(0, 10, 12.5, 2, 12.5, 13.5),
        Block.box(12, 5, 12.5, 14, 7.5, 13.5),
        Block.box(13, 7.5, 12.5, 15, 10, 13.5),
        Block.box(14, 10, 12.5, 16, 12.5, 13.5)), Direction.NORTH);

    public SetTopBoxBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<SetTopBoxBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE.get(state.getValue(FACING));
    }
}
