package com.shiningstage.create_shining_stage.monitor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Persisted selection list for camera items, stored in the item's Forge 1.20 NBT tag. */
public final class MonitorSelections {
    public static final int MAX_SELECTIONS = 256;
    private static final String TAG = "ShiningStageMonitorSelections";

    public record Selection(GlobalPos hint, UUID monitorId) {}

    private MonitorSelections() {}

    public static List<Selection> get(ItemStack stack) {
        if (!stack.hasTag()) return List.of();
        ListTag list = stack.getTag().getList(TAG, 10);
        if (list.isEmpty() && stack.getTag().hasUUID("BoundMonitorId") && stack.getTag().contains("BoundMonitor")) {
            CompoundTag legacy = stack.getTag().getCompound("BoundMonitor");
            Selection selection = readSelection(legacy, stack.getTag().getUUID("BoundMonitorId"));
            return selection == null ? List.of() : List.of(selection);
        }
        List<Selection> result = new ArrayList<>(Math.min(list.size(), MAX_SELECTIONS));
        for (int i = 0; i < Math.min(list.size(), MAX_SELECTIONS); i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.hasUUID("Id")) continue;
            Selection selection = readSelection(entry, entry.getUUID("Id"));
            if (selection != null) result.add(selection);
        }
        return List.copyOf(result);
    }

    private static Selection readSelection(CompoundTag tag, UUID id) {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
        if (dimension == null || !tag.contains("Pos")) return null;
        return new Selection(GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
            BlockPos.of(tag.getLong("Pos"))), id);
    }

    private static CompoundTag writeSelection(Selection selection) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", selection.hint().dimension().location().toString());
        tag.putLong("Pos", selection.hint().pos().asLong());
        tag.putUUID("Id", selection.monitorId());
        return tag;
    }

    public static boolean toggle(ItemStack stack, Selection selection, Collection<UUID> wallIds) {
        List<Selection> current = get(stack);
        boolean selected = current.stream().anyMatch(existing -> wallIds.contains(existing.monitorId()));
        if (!selected && current.size() >= MAX_SELECTIONS) return false;
        Map<UUID, Selection> unique = new LinkedHashMap<>();
        for (Selection existing : current)
            if (!selected || !wallIds.contains(existing.monitorId())) unique.put(existing.monitorId(), existing);
        if (!selected) unique.put(selection.monitorId(), selection);
        if (unique.isEmpty()) clear(stack);
        else {
            ListTag list = new ListTag();
            for (Selection entry : unique.values()) list.add(writeSelection(entry));
            stack.getOrCreateTag().put(TAG, list);
            stack.getTag().remove("BoundMonitor");
            stack.getTag().remove("BoundMonitorId");
        }
        return true;
    }

    public static void clear(ItemStack stack) {
        if (!stack.hasTag()) return;
        stack.getTag().remove(TAG);
        stack.getTag().remove("BoundMonitor");
        stack.getTag().remove("BoundMonitorId");
    }
}
