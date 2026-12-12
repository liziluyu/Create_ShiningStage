package com.shiningstage.create_shining_stage.compat.ae2;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.fml.ModList;

/** Keeps AE2 classes out of truss item handling when AE2 is absent. */
public final class Ae2Compat {
    private static final boolean LOADED = ModList.get().isLoaded("ae2");

    private Ae2Compat() {}

    public static InteractionResult tryPlaceTrussFacade(ItemStack stack, UseOnContext context) {
        return LOADED ? Ae2TrussFacade.tryPlace(stack, context) : InteractionResult.PASS;
    }

    public static void appendTrussTooltip(List<Component> tooltip) {
        if (LOADED) {
            tooltip.add(Component.translatable("block.create_shining_stage.truss.tooltip.ae2"));
        }
    }
}
