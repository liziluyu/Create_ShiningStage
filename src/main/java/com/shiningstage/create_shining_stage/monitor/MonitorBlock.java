package com.shiningstage.create_shining_stage.monitor;

import com.mojang.serialization.MapCodec;

import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.set_top_box.VideoNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import com.shiningstage.create_shining_stage.registry.ModBlocks;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.util.StringRepresentable;
import java.util.UUID;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.createmod.catnip.placement.IPlacementHelper;
import net.createmod.catnip.placement.PlacementHelpers;
import net.createmod.catnip.placement.PlacementOffset;
import java.util.ArrayList;
import java.util.function.Predicate;

public class MonitorBlock extends HorizontalDirectionalBlock implements IBE<MonitorBlockEntity>, IWrenchable {
    private static final VoxelShape NORTH_SOUTH_SHAPE = Block.box(0, 0, 4, 16, 16, 12);
    private static final VoxelShape EAST_WEST_SHAPE = Block.box(4, 0, 0, 12, 16, 16);
    private static final int PLACEMENT_HELPER = PlacementHelpers.register(new PlacementHelper());
    public static final MapCodec<MonitorBlock> CODEC = simpleCodec(MonitorBlock::new);
    public static final EnumProperty<HorizontalPart> HORIZONTAL = EnumProperty.create("horizontal", HorizontalPart.class);
    public static final EnumProperty<VerticalPart> VERTICAL = EnumProperty.create("vertical", VerticalPart.class);

    public enum HorizontalPart implements StringRepresentable {
        LEFT("left"), CENTER("center"), RIGHT("right"), SINGLE("single");
        private final String name;
        HorizontalPart(String name) { this.name = name; }
        @Override public String getSerializedName() { return name; }
    }

    public enum VerticalPart implements StringRepresentable {
        TOP("top"), MIDDLE("middle"), BOTTOM("bottom"), SINGLE("single");
        private final String name;
        VerticalPart(String name) { this.name = name; }
        @Override public String getSerializedName() { return name; }
    }

    public MonitorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
            .setValue(HORIZONTAL, HorizontalPart.SINGLE).setValue(VERTICAL, VerticalPart.SINGLE));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HORIZONTAL, VERTICAL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getHorizontalDirection().getOpposite();
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.Z ? NORTH_SOUTH_SHAPE : EAST_WEST_SHAPE;
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(this) || oldState.getValue(FACING) != state.getValue(FACING)) {
            scheduleRefresh(level, pos);
            for (Direction direction : Direction.values()) scheduleRefresh(level, pos.relative(direction));
        }
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                BlockPos neighborPos, boolean movedByPiston) {
        scheduleRefresh(level, pos);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!newState.is(this) || state.getValue(FACING) != newState.getValue(FACING)) {
            scheduleRefresh(level, pos);
            for (Direction direction : Direction.values()) scheduleRefresh(level, pos.relative(direction));
        }
    }

    static void scheduleRefresh(Level level, BlockPos pos) {
        if (level instanceof ServerLevel server) MonitorTopologyLifecycle.enqueue(server, pos);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        MonitorTopologyLifecycle.enqueue(level, pos);
    }

    @Override
    public Class<MonitorBlockEntity> getBlockEntityClass() {
        return MonitorBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends MonitorBlockEntity> getBlockEntityType() {
        return ModBlockEntityTypes.MONITOR.get();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            Player player, BlockHitResult hit) {
        if (player.getMainHandItem().isEmpty() && level.getBlockEntity(pos) instanceof MonitorBlockEntity monitor
            && monitor.isVideoSource()) {
            if (player instanceof ServerPlayer server && monitor.getMonitorId() != null)
                VideoNetwork.inspect(server, monitor.getMonitorId());
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return InteractionResult.PASS;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                               Player player, InteractionHand hand, net.minecraft.world.phys.BlockHitResult hit) {
        IPlacementHelper helper = PlacementHelpers.get(PLACEMENT_HELPER);
        if (!player.isShiftKeyDown() && player.mayBuild() && helper.matchesItem(stack)) {
            helper.getOffset(player, level, state, pos, hit)
                .placeInWorld(level, (BlockItem) stack.getItem(), player, hand, hit);
            return ItemInteractionResult.SUCCESS;
        }
        if (!stack.is(ModBlocks.CAMERA_ITEM.get()) && !stack.is(ModBlocks.SET_TOP_BOX_ITEM.get())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            MonitorWall.Wall wall = MonitorWall.find(level, pos);
            if (!wall.fullyLoaded()) {
                player.displayClientMessage(Component.translatable("block.create_shining_stage.monitor.unloaded"), true);
                return ItemInteractionResult.SUCCESS;
            }
            UUID monitorId = getBlockEntity(level, pos).getMonitorId();
            var ids = new ArrayList<UUID>();
            for (BlockPos member : wall.positions()) {
                if (level.getBlockEntity(member) instanceof MonitorBlockEntity monitor) ids.add(monitor.getMonitorId());
            }
            if (!MonitorSelections.toggle(stack,
                new MonitorSelections.Selection(GlobalPos.of(level.dimension(), pos), monitorId), ids)) {
                player.displayClientMessage(Component.translatable("block.create_shining_stage.monitor.selection_limit",
                    MonitorSelections.MAX_SELECTIONS), true);
                return ItemInteractionResult.SUCCESS;
            }
            player.displayClientMessage(Component.translatable("block.create_shining_stage.monitor.selected",
                MonitorSelections.get(stack).size()), true);
        }
        return ItemInteractionResult.SUCCESS;
    }

    private static class PlacementHelper implements IPlacementHelper {
        @Override
        public Predicate<ItemStack> getItemPredicate() {
            return stack -> stack.is(ModBlocks.MONITOR_ITEM.get());
        }

        @Override
        public Predicate<BlockState> getStatePredicate() {
            return state -> state.is(ModBlocks.MONITOR.get());
        }

        @Override
        public PlacementOffset getOffset(Player player, Level level, BlockState state, BlockPos pos, BlockHitResult hit) {
            var directions = IPlacementHelper.orderedByDistanceExceptAxis(pos, hit.getLocation(),
                state.getValue(FACING).getAxis(), direction -> {
                    BlockPos next = pos.relative(direction);
                    return level.hasChunkAt(next) && level.getBlockState(next).canBeReplaced();
                });
            if (directions.isEmpty()) return PlacementOffset.fail();
            return PlacementOffset.success(pos.relative(directions.getFirst()),
                placed -> placed.setValue(FACING, state.getValue(FACING)));
        }
    }
}
