package com.shiningstage.create_shining_stage.camera;

import com.mojang.serialization.MapCodec;

import com.shiningstage.create_shining_stage.monitor.MonitorBinding;
import com.shiningstage.create_shining_stage.monitor.MonitorBlockEntity;
import com.shiningstage.create_shining_stage.monitor.MonitorSelections;
import com.shiningstage.create_shining_stage.monitor.MonitorWall;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import java.util.UUID;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/** Camera endpoint whose block entity preserves its identity through structure assembly. */
public class CameraBlock extends HorizontalDirectionalBlock implements IBE<CameraBlockEntity>, IWrenchable {
    public static final MapCodec<CameraBlock> CODEC = simpleCodec(CameraBlock::new);

    public CameraBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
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
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        java.util.List<MonitorSelections.Selection> selections = MonitorSelections.get(stack);
        if (selections.isEmpty()) return;
        if (level.isClientSide) return;
        GlobalPos camera = GlobalPos.of(level.dimension(), pos);
        CameraBlockEntity cameraEntity = getBlockEntity(level, pos);
        UUID cameraId = cameraEntity.getCameraId();
        java.util.List<MonitorBinding.Target> resolvedTargets = new java.util.ArrayList<>(selections.size());
        for (MonitorSelections.Selection selection : selections) {
            if (!selection.hint().dimension().equals(level.dimension())) {
                if (placer instanceof Player player)
                    player.displayClientMessage(Component.translatable("block.create_shining_stage.camera.bind_failed"), true);
                return;
            }
            MonitorBinding.Target resolved = MonitorBinding.find(level, selection.monitorId());
            if (resolved == null || (!resolved.isMounted()
                && !MonitorWall.find(level, resolved.placed().getBlockPos()).fullyLoaded())) {
                if (placer instanceof Player player)
                    player.displayClientMessage(Component.translatable("block.create_shining_stage.camera.bind_failed"), true);
                return;
            }
            resolvedTargets.add(resolved);
        }
        for (MonitorBinding.Target resolved : resolvedTargets) {
            if (resolved.isMounted()) {
                MonitorBinding.bindMountedWall(resolved, camera, cameraId);
            } else if (resolved.placed() != null) {
                for (BlockPos member : MonitorWall.find(level, resolved.placed().getBlockPos()).positions())
                    if (level.getBlockEntity(member) instanceof MonitorBlockEntity monitor) monitor.setCamera(camera, cameraId);
            }
        }
        MonitorSelections.clear(stack);
        if (placer instanceof Player player)
            player.displayClientMessage(Component.translatable("block.create_shining_stage.camera.bound"), true);
    }
}
