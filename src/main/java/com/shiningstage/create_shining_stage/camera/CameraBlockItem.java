package com.shiningstage.create_shining_stage.camera;

import com.shiningstage.create_shining_stage.monitor.MonitorSelections;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import java.util.List;

/** A camera or set-top box can only be placed after its monitor target has been selected. */
public class CameraBlockItem extends BlockItem {
    public CameraBlockItem(Block block, Item.Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        List<MonitorSelections.Selection> selections = MonitorSelections.get(context.getItemInHand());
        if (selections.isEmpty() || CameraBlock.resolveTargets(context.getLevel(), selections) == null) {
            if (context.getPlayer() != null)
                context.getPlayer().displayClientMessage(Component.translatable(selections.isEmpty()
                        ? (getBlock() instanceof CameraBlock ? "block.create_shining_stage.camera.select_target"
                            : "gui.create_shining_stage.video.select")
                        : "block.create_shining_stage.camera.bind_failed"), true);
            return InteractionResult.FAIL;
        }
        return super.place(context);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && !MonitorSelections.get(stack).isEmpty()) {
            MonitorSelections.clear(stack);
            if (!level.isClientSide) player.displayClientMessage(
                Component.translatable("block.create_shining_stage.monitor.selected", 0), true);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        return super.use(level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getBlock() instanceof CameraBlock
            ? "item.create_shining_stage.camera.tooltip" : "item.create_shining_stage.set_top_box.tooltip"));
    }
}
