package com.shiningstage.create_shining_stage.monitor;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import com.shiningstage.create_shining_stage.camera.CameraViewing;
import com.shiningstage.create_shining_stage.camera.ClientCameraFeeds;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

/** The authored screen aperture, with its portion of the wall's shared camera image. */
public final class MonitorRenderer implements BlockEntityRenderer<MonitorBlockEntity> {
    private static final float SCREEN_SURFACE_OFFSET = 1.0f / 128;

    public MonitorRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public AABB getRenderBoundingBox(MonitorBlockEntity be) {
        return new AABB(be.getBlockPos());
    }

    @Override
    public int getViewDistance() {
        Minecraft minecraft = Minecraft.getInstance();
        return Math.max(CameraViewing.MONITOR_RANGE,
            minecraft.options.getEffectiveRenderDistance() * 16);
    }

    @Override
    public void render(MonitorBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int packedLight, int packedOverlay) {
        if (be.getLevel() == null) {
            return;
        }
        Direction facing = be.getBlockState().getValue(MonitorBlock.FACING);
        MonitorWall.Wall wall = MonitorWall.findForRender(be.getLevel(), be.getBlockPos());
        if (wall == null) {
            return;
        }
        MonitorScreenGeometry.Geometry geometry = MonitorScreenGeometry.get(
            wall.width(), wall.height(), wall.tileX(), wall.tileY());
        float width = ClientCameraFeeds.pixelSize(wall.width(), wall.height());
        float height = ClientCameraFeeds.pixelSize(wall.height(), wall.width());
        float u0 = ClientCameraFeeds.pixelOffset(wall.tileX(), wall.width(), wall.height()) / width;
        float v0 = ClientCameraFeeds.pixelOffset(wall.tileY(), wall.width(), wall.height()) / height;
        float u1 = u0 + geometry.pixelWidth() / width;
        float v1 = v0 + geometry.pixelHeight() / height;

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        float angle = switch (facing) {
            case EAST -> -90;
            case SOUTH -> 180;
            case WEST -> 90;
            default -> 0;
        };
        pose.mulPose(Axis.YP.rotationDegrees(angle));
        pose.translate(-0.5, -0.5, -0.5);
        float left = geometry.xMax() / 16;
        float right = geometry.xMin() / 16;
        float bottom = geometry.yMin() / 16;
        float top = geometry.yMax() / 16;
        // Keep the image slightly off the surface to avoid depth precision fighting at far view distances.
        float z = geometry.z() / 16 - SCREEN_SURFACE_OFFSET;
        // The dispatcher pose already includes Sable's sub-level projection or Create's
        // contraption transform. In that pose, the camera is at the origin; transform the
        // actual aperture centre and outward normal so visibility follows the rendered tile.
        Vector3f aperture = new Vector3f((left + right) * 0.5f, (bottom + top) * 0.5f, z);
        pose.last().pose().transformPosition(aperture);
        Vector3f normal = pose.last().normal().transform(new Vector3f(0, 0, -1));
        if (normal.dot(-aperture.x, -aperture.y, -aperture.z) <= 0) {
            pose.popPose();
            return;
        }
        RenderType type = ClientCameraFeeds.getRenderType(be, wall, aperture.lengthSquared());
        boolean stopped = type == null && ClientCameraFeeds.isStopped(be, wall);
        int color = type != null ? 0xFFFFFFFF : stopped ? 0xFF000000 : 0xFF180406;
        VertexConsumer out = buffers.getBuffer(type == null ? RenderType.debugQuads() : type);
        // Viewed from the north, +X is the viewer's left. FBO V=0 is the bottom.
        vertex(out, pose, left, bottom, z, u0, v0, type != null, color);
        vertex(out, pose, right, bottom, z, u1, v0, type != null, color);
        vertex(out, pose, right, top, z, u1, v1, type != null, color);
        vertex(out, pose, left, top, z, u0, v1, type != null, color);
        pose.popPose();
    }

    private static void vertex(VertexConsumer out, PoseStack pose, float x, float y, float z,
                               float u, float v, boolean picture, int color) {
        out.addVertex(pose.last().pose(), x, y, z).setColor(color);
        if (picture) {
            out.setUv(u, v);
        }
    }
}
