package com.shiningstage.create_shining_stage.speaker;

import com.mojang.serialization.MapCodec;

import com.shiningstage.create_shining_stage.microphone.MicrophoneBlockEntity;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlockEntity;
import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.set_top_box.VideoNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.registry.ModDataComponents;

import com.simibubi.create.foundation.block.IBE;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.jetbrains.annotations.Nullable;

public class SpeakerBlock extends HorizontalDirectionalBlock implements IBE<SpeakerBlockEntity> {
    public static final MapCodec<SpeakerBlock> CODEC = simpleCodec(SpeakerBlock::new);

    /**
     * Outline/collision shape: a single box covering the whole model (x 2..14, y 0..16, z 1..16 in
     * model units); the recess under the top cap is not worth carving out. Horizontal shapes are the
     * north one rotated to match the blockstate y-rotations.
     */
    private static final VoxelShape SHAPE_NORTH = Block.box(2, 0, 1, 14, 16, 16);
    private static final VoxelShape SHAPE_EAST = Block.box(0, 0, 2, 15, 16, 14);
    private static final VoxelShape SHAPE_SOUTH = Block.box(2, 0, 0, 14, 16, 15);
    private static final VoxelShape SHAPE_WEST = Block.box(1, 0, 2, 16, 16, 14);

    public SpeakerBlock(Properties properties) {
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

    // Grill faces the placer, the vanilla horizontal-block convention (ChestBlock/FurnaceBlock).
    // HorizontalDirectionalBlock supplies rotate/mirror, which is what lets structure blocks and the
    // Create wrench turn the speaker in 90-degree steps.
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // FACING is HORIZONTAL_FACING, so the default only ever covers NORTH (and unreachable UP/DOWN,
        // which the property type still admits - same idiom as vanilla TrapDoorBlock).
        return switch (state.getValue(FACING)) {
            case EAST -> SHAPE_EAST;
            case SOUTH -> SHAPE_SOUTH;
            case WEST -> SHAPE_WEST;
            default -> SHAPE_NORTH;
        };
    }

    @Override
    public Class<SpeakerBlockEntity> getBlockEntityClass() {
        return SpeakerBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends SpeakerBlockEntity> getBlockEntityType() {
        return ModBlockEntityTypes.SPEAKER.get();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker)
                || speaker.getVideoSource() == null) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server) VideoNetwork.inspectSpeaker(server, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    // The next placement consumes the selected source. Unbound speakers are silent decoration.
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer,
                            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        GlobalPos mic = stack.get(ModDataComponents.BOUND_MIC.get());
        var video = stack.get(ModDataComponents.BOUND_VIDEO.get());
        if (video != null) {
            stack.remove(ModDataComponents.BOUND_VIDEO.get());
            stack.remove(ModDataComponents.BOUND_MIC.get());
            if (level.isClientSide) return;
            if (video.hint().dimension().equals(level.dimension()) && (SetTopBoxBlockEntity.find(level, video.id()) != null
                || ContraptionEndpointIndex.setTopBox(level, video.id()) != null)
                && level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker) speaker.bindVideo(video.id());
            else warn(placer instanceof Player p ? p : null, "block.create_shining_stage.speaker.video_missing");
            return;
        }
        if (mic == null) {
            return;
        }
        // Spent by the placement, on both sides and before the side check: a held speaker carrying
        // BOUND_MIC means "the next one I place listens to this microphone", and the client draws that
        // microphone's outline straight from the component (SpeakerBindingOutliner) - left behind, the
        // component outlives the binding it marks and the outline keeps pointing at a microphone this
        // speaker will never be bound to. Vanilla hands setPlacedBy the player's own hand stack before
        // consuming one, so removing it here also updates the client on the placing tick, no round trip.
        // A bind that fails below is spent all the same; the warning says to click the microphone again.
        stack.remove(ModDataComponents.BOUND_MIC.get());
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker)) {
            return;
        }
        Player player = placer instanceof Player p ? p : null;
        if (!mic.dimension().equals(level.dimension())) {
            warn(player, "block.create_shining_stage.speaker.bind_failed_dimension");
            return;
        }
        // The bound microphone may be arbitrarily far away, and Level#getBlockEntity would sync-load —
        // even generate — the chunk it names. Ask isLoaded first (hasChunk with requireChunk = false, the
        // same predicate SoundRelayHandler#speakerPosition and the beam light poll use) and let an
        // unloaded microphone fail the bind with the warning that was written for exactly that case: before
        // this guard the warning was dead code, because the read itself brought the chunk up and the bind
        // then "succeeded".
        if (!level.isLoaded(mic.pos())
            || !(level.getBlockEntity(mic.pos()) instanceof MicrophoneBlockEntity micBe)) {
            warn(player, "block.create_shining_stage.speaker.bind_failed_unloaded");
            return;
        }
        speaker.bindTo(mic);
        micBe.addSpeaker(pos);
    }

    private static void warn(@Nullable Player player, String key) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key), true);
        }
    }

    // On break, unregister from the microphone so its bound-speaker set never leaks stale positions.
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState,
                            boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
            && level.getBlockEntity(pos) instanceof SpeakerBlockEntity speaker && speaker.getBoundMic() != null) {
            GlobalPos mic = speaker.getBoundMic();
            // isLoaded first, for the reason given in SoundRelayHandler#speakerPosition: the microphone may
            // sit in an unloaded chunk, and asking for its block entity would load that chunk just to drop
            // one position from its set. Skipping is self-consistent — the set keeps a stale position that
            // the relay already tolerates (it resolves every bound position per event and treats a miss as
            // silence), so nothing dangles that was not already allowed to.
            if (mic.dimension().equals(level.dimension()) && level.isLoaded(mic.pos())
                && level.getBlockEntity(mic.pos()) instanceof MicrophoneBlockEntity micBe) {
                micBe.removeSpeaker(pos);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
