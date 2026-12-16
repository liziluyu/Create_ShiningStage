package com.shiningstage.create_shining_stage.set_top_box;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.camera.CameraBlock;
import com.shiningstage.create_shining_stage.monitor.MonitorSelections;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.registry.ModDataComponents;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import com.simibubi.create.content.equipment.wrench.WrenchItem;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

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

public class SetTopBoxBlock extends HorizontalDirectionalBlock implements IBE<SetTopBoxBlockEntity>, IWrenchable {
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
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.is(ModBlocks.SPEAKER_ITEM.get())) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof SetTopBoxBlockEntity box) {
                stack.remove(ModDataComponents.BOUND_MIC.get());
                stack.set(ModDataComponents.BOUND_VIDEO.get(), new ModDataComponents.VideoBinding(
                    GlobalPos.of(level.dimension(), pos), box.getSourceId()));
                player.displayClientMessage(Component.translatable("block.create_shining_stage.speaker.video_bound"), true);
            }
            return ItemInteractionResult.SUCCESS;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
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

    @Override
    public Class<SetTopBoxBlockEntity> getBlockEntityClass() {
        return SetTopBoxBlockEntity.class;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntityType<? extends SetTopBoxBlockEntity> getBlockEntityType() {
        return ModBlockEntityTypes.SET_TOP_BOX.get();
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof SetTopBoxBlockEntity box)) return;
        var selections = MonitorSelections.get(stack);
        if (selections.isEmpty()) return;
        box.deferBinding(new CameraBlock.PendingBinding(placer, stack, selections));
        if (!level.captureBlockSnapshots) box.commitBinding();
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !level.restoringBlockSnapshots && !oldState.is(this)
            && level.getBlockEntity(pos) instanceof SetTopBoxBlockEntity box) box.commitBinding();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        var item = player.getMainHandItem().getItem();
        if (item instanceof BlockItem || item instanceof WrenchItem) return InteractionResult.PASS;
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof SetTopBoxBlockEntity box)
            VideoNetwork.open(serverPlayer, box);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
