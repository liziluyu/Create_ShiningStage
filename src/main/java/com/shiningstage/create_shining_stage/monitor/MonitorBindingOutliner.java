package com.shiningstage.create_shining_stage.monitor;

import com.shiningstage.create_shining_stage.camera.ContraptionEndpointIndex;

import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.compat.sable.SableCompat;
import com.shiningstage.create_shining_stage.registry.ModBlocks;

import org.joml.Vector4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;

import net.createmod.catnip.outliner.Outline;
import net.createmod.catnip.outliner.Outliner;
import net.createmod.catnip.render.PonderRenderTypes;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Outlines each selected camera's whole connected monitor wall. */
public final class MonitorBindingOutliner {
    private static final int COLOR = 0xFFCB74;
    private static final String SLOT_PREFIX = CreateShiningStage.MOD_ID + ":bound_monitor:";
    private static final Set<UUID> OUTLINED = new HashSet<>();
    private static final Set<UUID> SHOWN_THIS_TICK = new HashSet<>();
    private static final int[][] EDGES = {
        {0,1},{0,2},{0,4},{1,3},{1,5},{2,3},{2,6},{3,7},{4,5},{4,6},{5,7},{6,7}
    };

    private MonitorBindingOutliner() {}

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            reset();
            return;
        }
        ItemStack main = minecraft.player.getMainHandItem();
        ItemStack offhand = minecraft.player.getOffhandItem();
        SHOWN_THIS_TICK.clear();
        ClientLevel level = minecraft.level;
        if (main.is(ModBlocks.CAMERA_ITEM.get()) || main.is(ModBlocks.SET_TOP_BOX_ITEM.get())) showSelections(level, main);
        if (offhand.is(ModBlocks.CAMERA_ITEM.get()) || offhand.is(ModBlocks.SET_TOP_BOX_ITEM.get())) showSelections(level, offhand);
        OUTLINED.removeIf(id -> {
            if (SHOWN_THIS_TICK.contains(id)) return false;
            Outliner.getInstance().remove(SLOT_PREFIX + id);
            return true;
        });
    }

    private static void showSelections(ClientLevel level, ItemStack held) {
        for (MonitorSelections.Selection selection : MonitorSelections.get(held)) {
            if (!selection.hint().dimension().equals(level.dimension())) continue;
            UUID id = selection.monitorId();
            MonitorBlockEntity placed = MonitorBinding.findPlaced(level, id);
            if (placed != null && !placed.isRemoved()) {
                MonitorWall.Wall wall = MonitorWall.findForRender(level, placed.getBlockPos());
                AABB bounds = null;
                for (BlockPos pos : wall.positions()) {
                    if (!level.hasChunkAt(pos)) {
                        bounds = null;
                        break;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(ModBlocks.MONITOR.get())
                        || state.getValue(MonitorBlock.FACING) != wall.facing()) {
                        bounds = null;
                        break;
                    }
                    var shape = state.getShape(level, pos, CollisionContext.empty());
                    if (shape.isEmpty()) {
                        bounds = null;
                        break;
                    }
                    AABB part = shape.bounds().move(pos);
                    bounds = bounds == null ? part : bounds.minmax(part);
                }
                if (bounds != null) show(id, new PanelOutline(bounds,
                    (point, partialTick) -> SableCompat.toRenderWorldPosition(level, placed.getBlockPos(), point, partialTick)));
                continue;
            }
            MountedWall mounted = findMounted(level, id);
            if (mounted != null) {
                AABB bounds = null;
                for (BlockPos pos : mounted.positions) {
                    var info = mounted.contraption.getBlocks().get(pos);
                    if (info == null || !info.state().is(ModBlocks.MONITOR.get())) {
                        bounds = null;
                        break;
                    }
                    BlockState state = info.state();
                    var shape = state.getShape(level, pos, CollisionContext.empty());
                    if (shape.isEmpty()) {
                        bounds = null;
                        break;
                    }
                    AABB part = shape.bounds().move(pos);
                    bounds = bounds == null ? part : bounds.minmax(part);
                }
                if (bounds != null) show(id, new PanelOutline(bounds, (point, partialTick) -> {
                    Vec3 global = mounted.entity.toGlobalVector(point, partialTick);
                    return SableCompat.toRenderWorldPosition(level, mounted.entity.blockPosition(), global, partialTick);
                }));
            }
        }
    }

    private static void show(UUID id, PanelOutline outline) {
        OUTLINED.add(id);
        SHOWN_THIS_TICK.add(id);
        Outliner.getInstance().showOutline(SLOT_PREFIX + id, outline)
            .colored(COLOR).lineWidth(1 / 16f).disableCull().disableLineNormals();
    }

    public static void reset() {
        for (UUID id : OUTLINED) Outliner.getInstance().remove(SLOT_PREFIX + id);
        OUTLINED.clear();
        SHOWN_THIS_TICK.clear();
    }

    private static MountedWall findMounted(ClientLevel level, UUID wanted) {
        var indexed = ContraptionEndpointIndex.monitor(level, wanted);
        if (indexed == null) return null;
        var target = new MonitorBinding.Target(null, indexed.entity(), indexed.localPos(), indexed.info());
        return new MountedWall(indexed.entity(), indexed.entity().getContraption(), MonitorBinding.mountedWallMembers(target));
    }

    private record MountedWall(AbstractContraptionEntity entity, Contraption contraption, Set<BlockPos> positions) {}
    @FunctionalInterface private interface Projector { Vec3 project(Vec3 point, float partialTick); }

    private static final class PanelOutline extends Outline {
        private final AABB bounds;
        private final Projector projector;

        private PanelOutline(AABB bounds, Projector projector) {
            this.bounds = bounds;
            this.projector = projector;
        }

        @Override
        public void render(PoseStack pose, SuperRenderTypeBuffer buffer, Vec3 camera, float partialTick) {
            Vector4f color = colorTemp;
            params.loadColor(color);
            VertexConsumer lines = buffer.getBuffer(PonderRenderTypes.outlineSolid());
            Vec3[] corners = {
                new Vec3(bounds.minX, bounds.minY, bounds.minZ), new Vec3(bounds.maxX, bounds.minY, bounds.minZ),
                new Vec3(bounds.minX, bounds.maxY, bounds.minZ), new Vec3(bounds.maxX, bounds.maxY, bounds.minZ),
                new Vec3(bounds.minX, bounds.minY, bounds.maxZ), new Vec3(bounds.maxX, bounds.minY, bounds.maxZ),
                new Vec3(bounds.minX, bounds.maxY, bounds.maxZ), new Vec3(bounds.maxX, bounds.maxY, bounds.maxZ)
            };
            float width = params.getLineWidth();
            for (int[] edge : EDGES) {
                Vec3 a = projector.project(corners[edge[0]], partialTick);
                Vec3 b = projector.project(corners[edge[1]], partialTick);
                bufferCuboidLine(pose, lines, camera,
                    new org.joml.Vector3d(a.x, a.y, a.z), new org.joml.Vector3d(b.x, b.y, b.z),
                    width, color, LightTexture.FULL_BRIGHT, true);
            }
        }
    }
}
