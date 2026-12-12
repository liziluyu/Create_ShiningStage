package com.shiningstage.create_shining_stage.truss;

import java.util.List;

import com.shiningstage.create_shining_stage.compat.ae2.Ae2Compat;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;

/**
 * The truss item: a plain block item that is also a tool, because the same truss covers a Create
 * shaft (see {@link TrussBlock}) and an AE2 cable (see {@link Ae2Compat}).
 *
 * <p>This has to be an item subclass rather than a hook on the block, for one reason: the cover is
 * claimed through {@link Item#onItemUseFirst}, which runs <em>before</em> the clicked block's own use.
 * That ordering is not a preference - a cable bus uses the click itself to place parts and to open its
 * own UI, so a hook that ran after the block would never see the click at all. It is the same hook
 * AE2's own facade item uses.
 */
public class TrussBlockItem extends BlockItem {
    public TrussBlockItem(Block block, Item.Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        InteractionResult covered = Ae2Compat.tryPlaceTrussFacade(stack, context);
        return covered == InteractionResult.PASS ? super.onItemUseFirst(stack, context) : covered;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        Ae2Compat.appendTrussTooltip(tooltip);
    }
}
