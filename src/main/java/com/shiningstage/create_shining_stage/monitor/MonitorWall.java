package com.shiningstage.create_shining_stage.monitor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.shiningstage.create_shining_stage.camera.CameraBlockEntity;
import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;
import com.shiningstage.create_shining_stage.registry.ModBlocks;
import com.shiningstage.create_shining_stage.set_top_box.SetTopBoxBlockEntity;

import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

/** Finds same-facing connected monitor rectangles without loading chunks. */
public final class MonitorWall {
    private static final Map<Level, Map<BlockPos, Wall>> RENDER_CACHE = new IdentityHashMap<>();

    private MonitorWall() {}

    /** leftBottom is the screen's lower-left block as seen by a viewer facing it. tileY grows upward. */
    public record Wall(BlockPos leftBottom, Direction facing, int width, int height, int tileX, int tileY,
                       boolean fullyLoaded) {
        public boolean isSingle() { return width == 1 && height == 1; }

        /** Returns the first bound source in deterministic bottom-to-top, left-to-right order. */
        @Nullable
        public GlobalPos camera(Level level) {
            return level.getBlockEntity(leftBottom) instanceof MonitorBlockEntity monitor ? monitor.getCamera() : null;
        }

        @Nullable
        public UUID cameraId(Level level) {
            return level.getBlockEntity(leftBottom) instanceof MonitorBlockEntity monitor ? monitor.getCameraId() : null;
        }

        public boolean isVideoSource(Level level) {
            return level.getBlockEntity(leftBottom) instanceof MonitorBlockEntity monitor && monitor.isVideoSource();
        }

        public List<BlockPos> positions() {
            Direction right = facing.getCounterClockWise();
            List<BlockPos> positions = new ArrayList<>(width * height);
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++)
                    positions.add(leftBottom.offset(right.getStepX() * x, y, right.getStepZ() * x));
            return positions;
        }
    }

    public static Wall find(Level level, BlockPos pos) {
        return analyze(level, pos).wallFor(pos);
    }

    /** Per-frame cached variant for renderers which query once per monitor tile. */
    public static Wall findForRender(Level level, BlockPos pos) {
        BlockPos key = pos.immutable();
        Map<BlockPos, Wall> cache = RENDER_CACHE.computeIfAbsent(level, ignored -> new HashMap<>());
        Wall cached = cache.get(key);
        if (cached != null) return cached;
        Analysis analysis = analyze(level, key);
        for (BlockPos member : analysis.members) cache.put(member, analysis.wallFor(member));
        return cache.getOrDefault(key, analysis.wallFor(key));
    }

    /** Clear at the start of each Forge render tick. */
    public static void clearRenderCache() { RENDER_CACHE.clear(); }

    /** Recomputes model selectors for the loaded component after placement or a neighbor change. */
    public static void refresh(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        refreshBatch(level, List.of(pos.immutable()));
    }

    /** Refresh each connected component once even when every member was queued by one batch load. */
    public static void refreshBatch(Level level, Iterable<BlockPos> positions) {
        if (level.isClientSide) return;
        Set<BlockPos> visited = new HashSet<>();
        for (BlockPos pos : positions) {
            if (visited.contains(pos)) continue;
            Analysis analysis = analyze(level, pos);
            visited.addAll(analysis.members);
            refreshAnalysis(level, pos, analysis);
        }
    }

    private static void refreshAnalysis(Level level, BlockPos pos, Analysis analysis) {
        // A loaded fragment is not enough to safely rewrite whole-wall selectors or bindings.
        // Chunk lifecycle refreshes retry this once every edge chunk is available.
        if (!analysis.fullyLoaded) return;
        for (BlockPos member : analysis.members) {
            BlockState state = level.getBlockState(member);
            if (!state.is(ModBlocks.MONITOR.get())) continue;
            MonitorBlock.HorizontalPart horizontal = MonitorBlock.HorizontalPart.SINGLE;
            MonitorBlock.VerticalPart vertical = MonitorBlock.VerticalPart.SINGLE;
            if (analysis.rectangle) {
                int x = analysis.xOf(member) - analysis.minX;
                int y = member.getY() - analysis.minY;
                if (analysis.width > 1) {
                    horizontal = x == 0 ? MonitorBlock.HorizontalPart.LEFT
                        : x == analysis.width - 1 ? MonitorBlock.HorizontalPart.RIGHT : MonitorBlock.HorizontalPart.CENTER;
                }
                if (analysis.height > 1) {
                    vertical = y == 0 ? MonitorBlock.VerticalPart.BOTTOM
                        : y == analysis.height - 1 ? MonitorBlock.VerticalPart.TOP : MonitorBlock.VerticalPart.MIDDLE;
                }
            }
            BlockState updated = state.setValue(MonitorBlock.HORIZONTAL, horizontal)
                .setValue(MonitorBlock.VERTICAL, vertical);
            if (updated != state) level.setBlock(member, updated, 2);
        }
        if (analysis.rectangle) mergeBindings(level, analysis.wallFor(pos));
    }

    private static void mergeBindings(Level level, Wall wall) {
        List<BlockPos> members = wall.positions();
        Set<Binding> inspected = new HashSet<>();
        Binding selected = null;
        boolean conflict = false;
        for (BlockPos member : members) {
            if (!(level.getBlockEntity(member) instanceof MonitorBlockEntity monitor)
                || monitor.getCamera() == null) continue;
            Binding binding = new Binding(monitor.getCamera(), monitor.getCameraId(), monitor.isVideoSource());
            if (!inspected.add(binding) || !binding.hint.dimension().equals(level.dimension())) continue;
            if (binding.available(level)) {
                selected = binding;
                conflict = false;
                break;
            }
            // An absent UUID may be moving or unloaded. Don't erase competing unresolved bindings.
            if (selected == null) selected = binding;
            else if (binding.video != selected.video || binding.id == null || !binding.id.equals(selected.id)) conflict = true;
        }
        if (selected == null || conflict) return;
        for (BlockPos member : members) {
            if (level.getBlockEntity(member) instanceof MonitorBlockEntity monitor
                && (selected.video != monitor.isVideoSource() || !selected.hint.equals(monitor.getCamera())
                    || !java.util.Objects.equals(monitor.getCameraId(), selected.id))) {
                monitor.setCamera(selected.hint, selected.id, selected.video);
            }
        }
    }

    private record Binding(GlobalPos hint, @Nullable UUID id, boolean video) {
        boolean available(Level level) {
            if (video) return id != null && (SetTopBoxBlockEntity.find(level, id) != null
                || ContraptionEndpointIndex.setTopBox(level, id) != null);
            if (id != null) return CameraBlockEntity.find(level, id) != null
                || ContraptionEndpointIndex.camera(level, id) != null;
            BlockPos pos = hint.pos();
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk != null && chunk.getBlockEntity(pos) instanceof CameraBlockEntity;
        }
    }

    private static Analysis analyze(Level level, BlockPos pos) {
        BlockPos origin = pos.immutable();
        BlockState initial = stateIfLoaded(level, origin);
        if (initial == null)
            return new Analysis(origin, Direction.NORTH, Set.of(origin), false);
        if (!initial.is(ModBlocks.MONITOR.get()))
            return new Analysis(origin, Direction.NORTH, Set.of(origin), true);
        Direction facing = initial.getValue(MonitorBlock.FACING);
        Direction right = facing.getCounterClockWise();
        Set<BlockPos> component = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        boolean fullyLoaded = true;
        component.add(origin);
        queue.add(origin);
        Direction[] neighbors = {right, right.getOpposite(), Direction.UP, Direction.DOWN};
        while (!queue.isEmpty()) {
            BlockPos current = queue.removeFirst();
            for (Direction direction : neighbors) {
                BlockPos next = current.relative(direction);
                if (component.contains(next)) continue;
                BlockState state = stateIfLoaded(level, next);
                if (state == null) {
                    fullyLoaded = false;
                    continue;
                }
                if (state.is(ModBlocks.MONITOR.get()) && state.getValue(MonitorBlock.FACING) == facing) {
                    component.add(next);
                    queue.addLast(next);
                }
            }
        }
        return new Analysis(origin, facing, component, fullyLoaded);
    }

    @Nullable
    private static BlockState stateIfLoaded(Level level, BlockPos pos) {
        if (level instanceof VirtualRenderWorld) return level.getBlockState(pos);
        if (level instanceof net.minecraft.server.level.ServerLevel server) {
            var chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockState(pos);
        }
        return level.hasChunkAt(pos) ? level.getBlockState(pos) : null;
    }

    private static final class Analysis {
        final BlockPos origin;
        final Direction facing;
        final Direction right;
        final Set<BlockPos> members;
        final boolean fullyLoaded;
        final int minX, maxX, minY, maxY, width, height;
        final boolean rectangle;

        Analysis(BlockPos origin, Direction facing, Set<BlockPos> members, boolean fullyLoaded) {
            this.origin = origin;
            this.facing = facing;
            this.right = facing.getCounterClockWise();
            this.members = members;
            this.fullyLoaded = fullyLoaded;
            int lowX = Integer.MAX_VALUE, highX = Integer.MIN_VALUE;
            int lowY = Integer.MAX_VALUE, highY = Integer.MIN_VALUE;
            for (BlockPos member : members) {
                int x = xOf(member);
                lowX = Math.min(lowX, x); highX = Math.max(highX, x);
                lowY = Math.min(lowY, member.getY()); highY = Math.max(highY, member.getY());
            }
            minX = lowX; maxX = highX; minY = lowY; maxY = highY;
            width = maxX - minX + 1; height = maxY - minY + 1;
            rectangle = (long) width * height == members.size();
        }

        int xOf(BlockPos pos) { return pos.getX() * right.getStepX() + pos.getZ() * right.getStepZ(); }

        Wall wallFor(BlockPos pos) {
            if (!rectangle) return new Wall(pos.immutable(), facing, 1, 1, 0, 0, fullyLoaded);
            BlockPos leftBottom = origin.relative(right, minX - xOf(origin)).atY(minY);
            return new Wall(leftBottom, facing, width, height, xOf(pos) - minX, pos.getY() - minY, fullyLoaded);
        }
    }
}
