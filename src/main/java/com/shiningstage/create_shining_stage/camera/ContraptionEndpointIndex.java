package com.shiningstage.create_shining_stage.camera;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.jetbrains.annotations.Nullable;

/** One scan per captured structure, shared by viewing, placement, and selection outlines. */
public final class ContraptionEndpointIndex {
    private static final Map<Level, Map<Key, Entry>> BY_LEVEL = new WeakHashMap<>();
    private static final Map<AbstractContraptionEntity, Map<BlockPos, Key>> BY_ENTITY = new WeakHashMap<>();

    private ContraptionEndpointIndex() {}

    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof AbstractContraptionEntity entity) rebuild(entity);
    }

    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof AbstractContraptionEntity entity) remove(entity);
    }

    public static synchronized void reloaded(Contraption structure) {
        if (structure.entity != null && BY_ENTITY.containsKey(structure.entity)) rebuild(structure.entity);
    }

    private static synchronized void rebuild(AbstractContraptionEntity entity) {
        remove(entity);
        BY_ENTITY.put(entity, new HashMap<>());
        Contraption structure = entity.getContraption();
        if (structure != null) structure.getBlocks().forEach((pos, info) -> blockChanged(entity, pos, info));
    }

    private static synchronized void remove(AbstractContraptionEntity entity) {
        Map<BlockPos, Key> keys = BY_ENTITY.remove(entity);
        Map<Key, Entry> entries = BY_LEVEL.get(entity.level());
        if (keys == null || entries == null) return;
        for (Key key : keys.values()) {
            Entry entry = entries.get(key);
            if (entry != null && entry.entity.get() == entity) entries.remove(key);
        }
    }

    public static synchronized void blockChanged(AbstractContraptionEntity entity, BlockPos pos,
                                                 StructureBlockInfo info) {
        Map<BlockPos, Key> keys = BY_ENTITY.get(entity);
        if (keys == null) return;
        Key previous = keys.remove(pos);
        Key next = key(info);
        if (previous == null && next == null) return;
        Map<Key, Entry> entries = BY_LEVEL.computeIfAbsent(entity.level(), ignored -> new HashMap<>());
        if (previous != null) {
            Entry entry = entries.get(previous);
            if (entry != null && entry.entity.get() == entity && entry.pos.equals(pos)) entries.remove(previous);
        }
        if (next != null) {
            keys.put(pos.immutable(), next);
            entries.put(next, new Entry(new WeakReference<>(entity), pos.immutable()));
        }
    }

    @Nullable
    private static Key key(@Nullable StructureBlockInfo info) {
        if (info == null || info.nbt() == null) return null;
        boolean camera = info.state().is(ModBlocks.CAMERA.get());
        boolean monitor = info.state().is(ModBlocks.MONITOR.get());
        boolean box = info.state().is(ModBlocks.SET_TOP_BOX.get());
        if (!camera && !monitor && !box) return null;
        String tag = camera ? "CameraId" : monitor ? "MonitorId" : "SourceId";
        return info.nbt().hasUUID(tag) ? new Key(info.nbt().getUUID(tag), camera ? 1 : monitor ? 0 : 2) : null;
    }

    @Nullable
    public static Mounted monitor(Level level, UUID id) {
        return find(level, new Key(id, 0));
    }

    @Nullable
    public static Mounted camera(Level level, UUID id) {
        return find(level, new Key(id, 1));
    }

    @Nullable public static Mounted setTopBox(Level level, UUID id) { return find(level, new Key(id, 2)); }

    @Nullable
    private static synchronized Mounted find(Level level, Key key) {
        Map<Key, Entry> entries = BY_LEVEL.get(level);
        if (entries == null) return null;
        // A plain miss is final. Only a stale positive hit warrants one repair scan.
        for (int attempt = 0; attempt < 2; attempt++) {
            Entry entry = entries.get(key);
            if (entry == null) return null;
            AbstractContraptionEntity entity = entry.entity.get();
            if (entity == null || !entity.isAlive() || entity.level() != level) {
                entries.remove(key);
                return null;
            }
            Contraption structure = entity.getContraption();
            if (structure == null) return null;
            StructureBlockInfo info = structure.getBlocks().get(entry.pos);
            if (key.equals(key(info))) return new Mounted(entity, entry.pos, info);
            if (attempt == 0) rebuild(entity);
        }
        return null;
    }

    private record Key(UUID id, int type) {}
    private record Entry(WeakReference<AbstractContraptionEntity> entity, BlockPos pos) {}
    public record Mounted(AbstractContraptionEntity entity, BlockPos localPos, StructureBlockInfo info) {}
}
