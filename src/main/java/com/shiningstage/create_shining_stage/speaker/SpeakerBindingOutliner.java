package com.shiningstage.create_shining_stage.speaker;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.microphone.MicrophoneBlock;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlockEntity;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.registry.ModDataComponents;

import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Outlines the microphone or set-top box selected by the held speaker item. Drawn through
 * Create's own Outliner, which Ponder ticks and renders every frame, so the box gets the same
 * shape-following AABB, colour and line width as Create's binding outlines.
 */
public class SpeakerBindingOutliner {
    /**
     * Create's click-to-link selection colour (ClickToLinkBlockItem draws the block a linked item
     * points at in it), so a bound link reads as the same thing it does in Create.
     */
    private static final int COLOR = 0xFFCB74;

    /** Outline slot: one per player-visible binding, so nothing else's outline is overwritten. */
    private static final String OUTLINE_SLOT = CreateShiningStage.MOD_ID + ":bound_microphone";

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        Level level = minecraft.level;
        if (player == null || level == null) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (!held.is(ModBlocks.SPEAKER_ITEM.get())) {
            return;
        }
        var video = held.get(ModDataComponents.BOUND_VIDEO.get());
        GlobalPos source = video == null ? held.get(ModDataComponents.BOUND_MIC.get()) : video.hint();
        if (source == null || !source.dimension().equals(level.dimension()) || !level.isLoaded(source.pos())) {
            return;
        }

        BlockPos pos = source.pos();
        BlockState state = level.getBlockState(pos);
        // A bound microphone that is gone (broken, or its chunk is not loaded) has no shape to trace;
        // air's would be empty, but any other block there would only get a misleading box drawn on it.
        if (video != null ? !(level.getBlockEntity(pos) instanceof SetTopBoxBlockEntity box)
                || !video.id().equals(box.getSourceId()) : !(state.getBlock() instanceof MicrophoneBlock)) {
            return;
        }
        VoxelShape shape = state.getShape(level, pos);

        // Called every tick while the item is held: Outliner keeps an entry alive for one tick, and
        // fades it out over OutlineEntry.FADE_TICKS once this stops being called.
        Outliner.getInstance()
            .showAABB(OUTLINE_SLOT, shape.bounds()
                .move(pos))
            .colored(COLOR)
            .lineWidth(1 / 16f);
    }
}
