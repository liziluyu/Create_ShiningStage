package com.shiningstage.create_shining_stage.compat.ae2;

import java.util.function.Supplier;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

import net.minecraftforge.fml.ModList;

/** Keeps AE2 classes out of item registration and truss interactions when AE2 is absent. */
public final class Ae2Compat {
    private Ae2Compat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded("ae2");
    }

    public static Item createFacadeItem(Item.Properties properties) {
        return isLoaded() ? Ae2TrussFacade.createFacadeItem(properties) : new Item(properties);
    }

    public static InteractionResult tryPlaceTrussFacade(ItemStack stack, UseOnContext context,
                                                         Supplier<? extends Item> facadeItem) {
        return isLoaded()
            ? Ae2TrussFacade.tryPlace(stack, context, facadeItem.get()) : InteractionResult.PASS;
    }
}
