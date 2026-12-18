package com.shiningstage.create_shining_stage.monitor;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.camera.ContraptionUpdateTags;
import com.shiningstage.create_shining_stage.registry.ModBlockEntityTypes;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.registry.StageNetwork;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import org.jetbrains.annotations.Nullable;

/** Resolves loaded monitor identities without requesting chunks. */
public final class MonitorBinding {
    private static final Map<Level, Map<UUID, WeakReference<MonitorBlockEntity>>> LOADED = new WeakHashMap<>();
    private MonitorBinding() {}

    static void register(MonitorBlockEntity monitor) {
        if (monitor.getLevel() == null || monitor.monitorIdForRegistry() == null) return;
        synchronized (LOADED) {
            LOADED.computeIfAbsent(monitor.getLevel(), ignored -> new HashMap<>())
                .put(monitor.monitorIdForRegistry(), new WeakReference<>(monitor));
        }
    }

    static void unregister(MonitorBlockEntity monitor) {
        if (monitor.getLevel() == null || monitor.monitorIdForRegistry() == null) return;
        synchronized (LOADED) {
            Map<UUID, WeakReference<MonitorBlockEntity>> byId = LOADED.get(monitor.getLevel());
            WeakReference<MonitorBlockEntity> reference = byId == null ? null : byId.get(monitor.monitorIdForRegistry());
            if (reference != null && reference.get() == monitor) byId.remove(monitor.monitorIdForRegistry());
        }
    }

    @Nullable
    public static MonitorBlockEntity findPlaced(Level level, UUID id) {
        synchronized (LOADED) {
            WeakReference<MonitorBlockEntity> reference = LOADED.getOrDefault(level, Map.of()).get(id);
            MonitorBlockEntity monitor = reference == null ? null : reference.get();
            if (monitor != null && !monitor.isRemoved() && monitor.getLevel() == level
                && id.equals(monitor.monitorIdForRegistry())) {
                BlockPos pos = monitor.getBlockPos();
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) return null;
                if (chunk.getBlockEntity(pos) == monitor) return monitor;
            }
            if (reference != null) {
                Map<UUID, WeakReference<MonitorBlockEntity>> byId = LOADED.get(level);
                if (byId != null && byId.get(id) == reference) byId.remove(id);
            }
            return null;
        }
    }

    @Nullable
    public static Mounted findMounted(ServerLevel level, UUID id) {
        var indexed = ContraptionEndpointIndex.monitor(level, id);
        return indexed == null ? null : new Mounted(indexed.entity(), indexed.localPos(), indexed.info());
    }

    @Nullable
    public static Target find(Level level, UUID id) {
        MonitorBlockEntity placed = findPlaced(level, id);
        if (placed != null) return new Target(placed, null, null, null);
        if (level instanceof ServerLevel server) {
            Mounted mounted = findMounted(server, id);
            if (mounted != null) return new Target(null, mounted.entity(), mounted.localPos(), mounted.info());
        }
        return null;
    }

    private static final String[] SYNC_FIELDS = {"Camera", "CameraId", "VideoSource", "MonitorId", "x", "y", "z", "id"};

    /** Updates both the live structure and the update-tag copy used for later contraption spawns. */
    static void updateMountedBlock(AbstractContraptionEntity entity, StructureBlockInfo updated) {
        BlockPos pos = updated.pos();
        Contraption contraption = entity.getContraption();
        entity.setBlock(pos, updated);
        Map<BlockPos, CompoundTag> updateTags = ((ContraptionUpdateTags) (Object) contraption)
            .createShiningStage$getUpdateTags();
        CompoundTag updateTag = updateTags.get(pos);
        updateTag = updateTag == null ? new CompoundTag() : updateTag.copy();
        CompoundTag blockTag = updated.nbt();
        if (blockTag != null) {
            for (String key : SYNC_FIELDS) {
                if (blockTag.contains(key)) updateTag.put(key, blockTag.get(key).copy());
                else updateTag.remove(key);
            }
        }
        updateTags.put(pos.immutable(), updateTag);
        StageNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity),
            new MonitorBlockDataPayload(entity.getId(), pos, updateTag.copy()));
    }

    static CompoundTag withMonitorId(@Nullable CompoundTag source, UUID id, BlockPos localPos, BlockState state) {
        CompoundTag tag = source == null ? new CompoundTag() : source.copy();
        tag.putUUID("MonitorId", id);
        tag.putInt("x", localPos.getX());
        tag.putInt("y", localPos.getY());
        tag.putInt("z", localPos.getZ());
        tag.putString("id", net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE
            .getKey(ModBlockEntityTypes.MONITOR.get()).toString());
        return tag;
    }

    static void bindTag(CompoundTag tag, GlobalPos camera, UUID cameraId) {
        bindTag(tag, camera, cameraId, false);
    }

    static void bindTag(CompoundTag tag, GlobalPos camera, UUID cameraId, boolean videoSource) {
        GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, camera).result().ifPresent(value -> tag.put("Camera", value));
        tag.putUUID("CameraId", cameraId);
        tag.putBoolean("VideoSource", videoSource);
    }

    public static void bindMountedWall(Target target, GlobalPos camera, UUID cameraId) {
        bindMountedWall(target, camera, cameraId, false);
    }

    public static void bindMountedWall(Target target, GlobalPos camera, UUID cameraId, boolean videoSource) {
        if (target.entity() == null || target.localPos() == null || target.info() == null) return;
        var contraption = target.entity().getContraption();
        for (BlockPos member : mountedWallMembers(target)) {
            StructureBlockInfo info = contraption.getBlocks().get(member);
            CompoundTag tag = withMonitorId(info.nbt(),
                info.nbt() != null && info.nbt().hasUUID("MonitorId") ? info.nbt().getUUID("MonitorId") : UUID.randomUUID(),
                member, info.state());
            bindTag(tag, camera, cameraId, videoSource);
            StructureBlockInfo updated = new StructureBlockInfo(member, info.state(), tag);
            updateMountedBlock(target.entity(), updated);
        }
    }

    /** Members of the connected rectangular wall containing a mounted monitor. */
    public static Set<BlockPos> mountedWallMembers(Target target) {
        if (target.entity() == null || target.localPos() == null || target.info() == null) return Set.of();
        var contraption = target.entity().getContraption();
        BlockPos origin = target.localPos();
        BlockState originState = target.info().state();
        Direction right = originState.getValue(MonitorBlock.FACING).getCounterClockWise();
        Direction[] directions = {right, right.getOpposite(), Direction.UP, Direction.DOWN};
        Set<BlockPos> members = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        members.add(origin);
        queue.add(origin);
        while (!queue.isEmpty()) {
            BlockPos current = queue.removeFirst();
            for (Direction direction : directions) {
                BlockPos next = current.relative(direction);
                StructureBlockInfo info = contraption.getBlocks().get(next);
                if (info == null || !info.state().is(ModBlocks.MONITOR.get())
                    || info.state().getValue(MonitorBlock.FACING) != originState.getValue(MonitorBlock.FACING)) continue;
                if (members.add(next)) queue.addLast(next);
            }
        }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (BlockPos member : members) {
            int x = member.getX() * right.getStepX() + member.getZ() * right.getStepZ();
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, member.getY()); maxY = Math.max(maxY, member.getY());
        }
        long rectangleArea = (long) (maxX - minX + 1) * (maxY - minY + 1);
        return rectangleArea == members.size() ? Set.copyOf(members) : Set.of(origin);
    }

    /** Returns stable IDs for every member, assigning/syncing any legacy members that lacked one. */
    public static Set<UUID> mountedWallIds(Target target) {
        if (target.entity() == null) return Set.of();
        Set<UUID> ids = new HashSet<>();
        for (BlockPos member : mountedWallMembers(target)) {
            StructureBlockInfo info = target.entity().getContraption().getBlocks().get(member);
            if (info == null) continue;
            CompoundTag tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
            UUID id = tag.hasUUID("MonitorId") ? tag.getUUID("MonitorId") : UUID.randomUUID();
            tag = withMonitorId(tag, id, member, info.state());
            if (info.nbt() == null || !info.nbt().hasUUID("MonitorId")) {
                StructureBlockInfo updated = new StructureBlockInfo(member, info.state(), tag);
                updateMountedBlock(target.entity(), updated);
            }
            ids.add(id);
        }
        return Set.copyOf(ids);
    }

    public record Mounted(AbstractContraptionEntity entity, BlockPos localPos, StructureBlockInfo info) {}
    public record Target(@Nullable MonitorBlockEntity placed, @Nullable AbstractContraptionEntity entity,
                         @Nullable BlockPos localPos, @Nullable StructureBlockInfo info) {
        public boolean isMounted() { return entity != null; }
    }

    public record MonitorBlockDataPayload(int entityId, BlockPos localPos, CompoundTag nbt) {
        public static void encode(MonitorBlockDataPayload payload, FriendlyByteBuf buf) {
            buf.writeVarInt(payload.entityId());
            buf.writeBlockPos(payload.localPos());
            buf.writeNbt(payload.nbt());
        }

        public static MonitorBlockDataPayload decode(FriendlyByteBuf buf) {
            return new MonitorBlockDataPayload(buf.readVarInt(), buf.readBlockPos(),
                java.util.Objects.requireNonNull(buf.readNbt()));
        }

        public static void handle(MonitorBlockDataPayload payload, java.util.function.Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> MonitorBindingClient.apply(payload));
            context.setPacketHandled(true);
        }
    }
}
