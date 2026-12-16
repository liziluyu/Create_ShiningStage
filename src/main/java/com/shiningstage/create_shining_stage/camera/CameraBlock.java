package com.shiningstage.create_shining_stage.camera;

import com.mojang.serialization.MapCodec;

import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.monitor.MonitorBlockEntity;
import com.shiningstage.create_shining_stage.monitor.MonitorSelections;
import com.shiningstage.create_shining_stage.monitor.MonitorWall;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlock;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlockEntity;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;
import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Camera endpoint whose block entity preserves its identity through structure assembly. */
public class CameraBlock extends HorizontalDirectionalBlock implements IBE<CameraBlockEntity>, IWrenchable {
    public static final MapCodec<CameraBlock> CODEC = simpleCodec(CameraBlock::new);
    public static final BooleanProperty HANGING = BlockStateProperties.HANGING;

    // The hood and carry handle use their outer bounds, including the shallow recesses.
    private static final VoxelShape BODY = Shapes.or(
        Block.box(3, 3, 6, 13, 13, 16),
        Block.box(13, 5, 7, 15, 11, 15),
        Block.box(4, 4, 2, 12, 12, 6),
        Block.box(3.5, 3.5, 3, 12.5, 12.5, 5),
        Block.box(2, 3, 0, 14, 13, 2),
        Block.box(6, 13, 5, 10, 16, 15));
    private static final VoxelShaper HANGING_SHAPES = VoxelShaper.forHorizontal(BODY, Direction.NORTH);
    private static final VoxelShaper STANDING_SHAPES = VoxelShaper.forHorizontal(Shapes.or(BODY,
        Block.box(4, 0, 5, 12, 1, 13),
        Block.box(6, 1, 7, 10, 3, 11)), Direction.NORTH);

    public CameraBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HANGING, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HANGING);
    }

    @Override
    public Class<CameraBlockEntity> getBlockEntityClass() {
        return CameraBlockEntity.class;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntityType<? extends CameraBlockEntity> getBlockEntityType() {
        return ModBlockEntityTypes.CAMERA.get();
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        return withMount(state, context.getLevel().getBlockState(context.getClickedPos().below()));
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return direction == Direction.DOWN ? withMount(state, neighborState)
            : super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @SuppressWarnings("deprecation") // A solid stand such as the tripod need not have a full top face.
    static BlockState withMount(BlockState state, BlockState below) {
        return state.setValue(HANGING, !below.isSolid());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return (state.getValue(HANGING) ? HANGING_SHAPES : STANDING_SHAPES).get(state.getValue(FACING));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        List<MonitorSelections.Selection> selections = MonitorSelections.get(stack);
        if (selections.isEmpty() || !(level.getBlockEntity(pos) instanceof CameraBlockEntity camera)) return;
        // CommonHooks calls onPlace only after all placement listeners accepted the snapshots.
        // Other placement paths have already called onPlace before setPlacedBy.
        camera.deferBinding(new PendingBinding(placer, stack, selections));
        if (!level.captureBlockSnapshots) camera.commitBinding();
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !level.restoringBlockSnapshots && !oldState.is(this)
            && level.getBlockEntity(pos) instanceof CameraBlockEntity camera) camera.commitBinding();
    }

    /** A target can disappear during a placement event, before NeoForge commits the stack. */
    public static void validatePlacement(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        PendingBinding pending;
        if (event.getPlacedBlock().getBlock() instanceof CameraBlock
            && level.getBlockEntity(event.getPos()) instanceof CameraBlockEntity camera) pending = camera.pendingBinding();
        else if (event.getPlacedBlock().getBlock() instanceof SetTopBoxBlock
            && level.getBlockEntity(event.getPos()) instanceof SetTopBoxBlockEntity box) pending = box.pendingBinding();
        else return;
        if (pending != null && resolveTargets(level, pending.selections()) == null) {
            event.setCanceled(true);
            pending.failed();
        }
    }

    @Nullable
    static List<MonitorBinding.Target> resolveTargets(Level level, List<MonitorSelections.Selection> selections) {
        List<MonitorBinding.Target> targets = new ArrayList<>(selections.size());
        for (MonitorSelections.Selection selection : selections) {
            if (!selection.hint().dimension().equals(level.dimension())) return null;
            if (level.isClientSide) continue;
            MonitorBinding.Target target = MonitorBinding.find(level, selection.monitorId());
            if (target == null || (!target.isMounted()
                && !MonitorWall.find(level, target.placed().getBlockPos()).fullyLoaded())) return null;
            targets.add(target);
        }
        return targets;
    }

    public record PendingBinding(@Nullable LivingEntity placer, ItemStack stack, List<MonitorSelections.Selection> selections) {
        public void failed() {
            if (placer instanceof Player player)
                player.displayClientMessage(Component.translatable("block.create_shining_stage.camera.bind_failed"), true);
        }

        public void commit(CameraBlockEntity cameraEntity) {
            commitFrom(cameraEntity.getLevel(), cameraEntity.getBlockPos(), cameraEntity.getCameraId(), false);
        }

        public void commit(SetTopBoxBlockEntity box) {
            commitFrom(box.getLevel(), box.getBlockPos(), box.getSourceId(), true);
        }

        private void commitFrom(Level level, BlockPos sourcePos, UUID cameraId, boolean videoSource) {
            if (level == null) return;
            List<MonitorBinding.Target> resolvedTargets = resolveTargets(level, selections);
            if (resolvedTargets == null) {
                failed();
                return;
            }
            GlobalPos camera = GlobalPos.of(level.dimension(), sourcePos);
            for (MonitorBinding.Target resolved : resolvedTargets) {
                if (resolved.isMounted()) {
                    MonitorBinding.bindMountedWall(resolved, camera, cameraId, videoSource);
                } else if (resolved.placed() != null) {
                    for (BlockPos member : MonitorWall.find(level, resolved.placed().getBlockPos()).positions())
                        if (level.getBlockEntity(member) instanceof MonitorBlockEntity monitor) monitor.setCamera(camera, cameraId, videoSource);
                }
            }
            if (MonitorSelections.get(stack).equals(selections)) MonitorSelections.clear(stack);
            if (placer instanceof Player player)
                player.displayClientMessage(Component.translatable(videoSource
                    ? "gui.create_shining_stage.video.bound" : "block.create_shining_stage.camera.bound"), true);
        }
    }
}
