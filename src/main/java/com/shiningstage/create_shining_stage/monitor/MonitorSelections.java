package com.shiningstage.create_shining_stage.monitor;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import com.shiningstage.create_shining_stage.registry.ModDataComponents;

import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared, persisted selection list for camera items. */
public final class MonitorSelections {
    public static final int MAX_SELECTIONS = 256;
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.comapFlatMap(value -> {
        try {
            return DataResult.success(UUID.fromString(value));
        } catch (IllegalArgumentException exception) {
            return DataResult.error(() -> "Invalid monitor UUID");
        }
    }, UUID::toString);
    public record Selection(GlobalPos hint, UUID monitorId) {
        public static final Codec<Selection> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            GlobalPos.CODEC.fieldOf("hint").forGetter(Selection::hint),
            UUID_CODEC.fieldOf("monitor_id")
                .forGetter(Selection::monitorId)
        ).apply(instance, Selection::new));
        public static final StreamCodec<RegistryFriendlyByteBuf, Selection> STREAM_CODEC = StreamCodec.of(
            (buf, selection) -> {
                GlobalPos.STREAM_CODEC.encode(buf, selection.hint());
                buf.writeUUID(selection.monitorId());
            }, buf -> new Selection(GlobalPos.STREAM_CODEC.decode(buf), buf.readUUID()));
    }

    public static final Codec<List<Selection>> CODEC = Selection.CODEC.listOf(0, MAX_SELECTIONS).xmap(List::copyOf, List::copyOf);
    public static final StreamCodec<RegistryFriendlyByteBuf, List<Selection>> STREAM_CODEC =
        StreamCodec.of((buf, selections) -> {
            if (selections.size() > MAX_SELECTIONS) throw new EncoderException("Too many selected monitors");
            buf.writeVarInt(selections.size());
            for (Selection selection : selections) Selection.STREAM_CODEC.encode(buf, selection);
        }, buf -> {
            int size = buf.readVarInt();
            if (size < 0 || size > MAX_SELECTIONS) throw new DecoderException("Too many selected monitors");
            List<Selection> selections = new ArrayList<>(size);
            for (int i = 0; i < size; i++) selections.add(Selection.STREAM_CODEC.decode(buf));
            return List.copyOf(selections);
        });

    private MonitorSelections() {}

    /** Returns a snapshot; old single-target stacks are transparently read as a one-entry list. */
    public static List<Selection> get(ItemStack stack) {
        List<Selection> selections = stack.get(ModDataComponents.MONITOR_SELECTIONS.get());
        if (selections != null) return List.copyOf(selections);
        GlobalPos hint = stack.get(ModDataComponents.BOUND_MONITOR.get());
        UUID id = stack.get(ModDataComponents.BOUND_MONITOR_ID.get());
        return hint == null || id == null ? List.of() : List.of(new Selection(hint, id));
    }

    /** Toggles a whole wall by its member identities, and keeps the clicked member as its resolution hint. */
    public static boolean toggle(ItemStack stack, Selection selection, Collection<UUID> wallIds) {
        List<Selection> current = get(stack);
        boolean selected = current.stream().anyMatch(existing -> wallIds.contains(existing.monitorId()));
        if (!selected && current.size() >= MAX_SELECTIONS) return false;
        Map<UUID, Selection> unique = new LinkedHashMap<>();
        for (Selection existing : current)
            if (!selected || !wallIds.contains(existing.monitorId())) unique.put(existing.monitorId(), existing);
        if (!selected) unique.put(selection.monitorId(), selection);
        if (unique.isEmpty()) {
            clear(stack);
        } else {
            stack.set(ModDataComponents.MONITOR_SELECTIONS.get(), List.copyOf(unique.values()));
            stack.remove(ModDataComponents.BOUND_MONITOR.get());
            stack.remove(ModDataComponents.BOUND_MONITOR_ID.get());
        }
        return true;
    }

    public static void clear(ItemStack stack) {
        stack.remove(ModDataComponents.MONITOR_SELECTIONS.get());
        stack.remove(ModDataComponents.BOUND_MONITOR.get());
        stack.remove(ModDataComponents.BOUND_MONITOR_ID.get());
    }
}
