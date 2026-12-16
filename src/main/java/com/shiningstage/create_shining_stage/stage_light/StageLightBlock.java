package com.shiningstage.create_shining_stage.stage_light;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.equipment.wrench.WrenchItem;

import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Shared mounting, dye and switch behavior for single and twin decorative lights. */
public abstract class StageLightBlock extends HorizontalDirectionalBlock implements IWrenchable {
    public static final BooleanProperty HANGING = BlockStateProperties.HANGING;
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    // Like a wooden door, remember the input separately from the manually adjustable state.
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    // 0..15 are vanilla dye IDs. The original warm lens is distinct from white dye.
    public static final int UNDYED = 16;
    public static final IntegerProperty COLOR = IntegerProperty.create("color", 0, UNDYED);

    private final VoxelShaper ground;
    private final VoxelShaper hanging;

    protected StageLightBlock(Properties properties, VoxelShaper ground, VoxelShaper hanging) {
        super(properties.lightLevel(state -> state.getValue(LIT) ? 15 : 0));
        this.ground = ground;
        this.hanging = hanging;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
            .setValue(HANGING, false).setValue(LIT, false).setValue(POWERED, false).setValue(COLOR, UNDYED));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HANGING, LIT, POWERED, COLOR);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Direction face = context.getClickedFace();
        boolean hanging = face == Direction.DOWN
            || (face.getAxis().isHorizontal() && context.getClickLocation().y - pos.getY() > 0.5);
        boolean powered = context.getLevel().hasNeighborSignal(pos);
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
            .setValue(HANGING, hanging).setValue(POWERED, powered).setValue(LIT, powered);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                               Player player, InteractionHand hand, BlockHitResult hit) {
        int color;
        if (stack.getItem() instanceof DyeItem dye) {
            color = dye.getDyeColor().getId();
        } else if (stack.is(Items.AMETHYST_SHARD)) {
            color = UNDYED;
        } else {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide && state.getValue(COLOR) != color) {
            level.setBlock(pos, state.setValue(COLOR, color), Block.UPDATE_CLIENTS);
            level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 0.3f, 1f);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        // Main-hand default interaction runs before wrench use and before the offhand gets a turn.
        ItemStack offhand = player.getOffhandItem();
        if (player.getMainHandItem().getItem() instanceof WrenchItem
            || offhand.getItem() instanceof WrenchItem || offhand.getItem() instanceof DyeItem
            || offhand.is(Items.AMETHYST_SHARD)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            boolean lit = !state.getValue(LIT);
            level.setBlock(pos, state.setValue(LIT, lit), Block.UPDATE_CLIENTS);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, lit ? 0.6f : 0.5f);
            level.gameEvent(player, lit ? GameEvent.BLOCK_ACTIVATE : GameEvent.BLOCK_DEACTIVATE, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor,
                                   BlockPos fromPos, boolean moving) {
        if (level.isClientSide) return;
        boolean powered = level.hasNeighborSignal(pos);
        if (state.getValue(POWERED) != powered) {
            level.setBlock(pos, state.setValue(POWERED, powered).setValue(LIT, powered), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return (state.getValue(HANGING) ? hanging : ground).get(state.getValue(FACING));
    }
}
