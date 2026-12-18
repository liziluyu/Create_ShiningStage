package com.shiningstage.create_shining_stage.truss;

import java.util.function.Supplier;

import com.shiningstage.create_shining_stage.compat.ae2.Ae2Compat;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;

import org.jetbrains.annotations.Nullable;

/** Block item for the truss, with the optional AE2 cable-cover interaction kept isolated. */
public class TrussBlockItem extends BlockItem {
    @Nullable
    private final Supplier<? extends Item> facadeItem;

    public TrussBlockItem(Block block, Item.Properties properties) {
        this(block, properties, null);
    }

    /**
     * @param facadeItem supplier for the AE2-only, hidden IFacadeItem registered by the mod item
     *                   registry; keep null when AE2 is absent
     */
    public TrussBlockItem(Block block, Item.Properties properties,
                          @Nullable Supplier<? extends Item> facadeItem) {
        super(block, properties);
        this.facadeItem = facadeItem;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (facadeItem != null) {
            InteractionResult covered = Ae2Compat.tryPlaceTrussFacade(stack, context, facadeItem);
            if (covered != InteractionResult.PASS) {
                return covered;
            }
        }
        return super.onItemUseFirst(stack, context);
    }

}
