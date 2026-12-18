package com.shiningstage.create_shining_stage.camera;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Shared lens projection for drawing, disk previews and missing-chunk requests. */
final class CameraFrustum {
    final PoseStack view = new PoseStack();
    final int distance;
    final Matrix4f projection;
    final Frustum bounds;

    CameraFrustum(Vec3 eye, Quaternionf orientation, int range, float aspect) {
        distance = CameraRange.clamp(range) * 16;
        projection = new Matrix4f().perspective((float) Math.toRadians(70), aspect, .05f, distance + 16);
        view.mulPose(new Quaternionf(orientation).conjugate());
        bounds = new Frustum(view.last().pose(), projection);
        bounds.prepare(eye.x, eye.y, eye.z);
    }

    boolean intersectsColumn(ClientLevel level, int x, int z) {
        // Test the whole column, including partially visible edges and tilted lenses.
        int left = x << 4;
        int back = z << 4;
        return bounds.isVisible(new AABB(left, level.getMinBuildHeight(), back,
            left + 16, level.getMaxBuildHeight(), back + 16));
    }
}
