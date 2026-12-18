package com.shiningstage.create_shining_stage.camera;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;

import com.shiningstage.create_shining_stage.spotlight.SpotlightRenderer;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * A separate draw before GameRenderer starts the main frame. Never run renderLevel, rebuild the
 * player's visible chunks, or start another shader-pack pass. Only the dispatchers are borrowed.
 */
public final class CameraScene {
    private static final Lens LENS = new Lens();
    private static RenderTarget target;
    private static MultiBufferSource.BufferSource buffers;

    private CameraScene() {}

    public static Camera activeCamera() {
        return target != null && RenderSystem.isOnRenderThread() ? LENS : null;
    }

    public static RenderTarget activeTarget() {
        return RenderSystem.isOnRenderThread() ? target : null;
    }

    static void reset() {
        buffers = null;
        LENS.reset();
    }

    static void render(Minecraft mc, RenderTarget output, Marker observer,
                       ClientCameraSources.CameraPose pose, float tick, float aspect) {
        ClientLevel level = mc.level;
        Vec3 eye = pose.position();
        int distance = CameraRange.clamp(pose.range()) * 16;
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), aspect, .05f, distance + 16);
        PoseStack view = new PoseStack();
        view.mulPose(new Quaternionf(pose.orientation()).conjugate());
        Matrix4f rotation = view.last().pose();
        Frustum frustum = new Frustum(rotation, projection);
        frustum.prepare(eye.x, eye.y, eye.z);
        var entities = mc.getEntityRenderDispatcher();
        var blocks = mc.getBlockEntityRenderDispatcher();
        Camera oldCamera = entities.camera;
        var oldOrientation = entities.cameraOrientation();
        var oldPick = entities.crosshairPickEntity;
        var oldBlockCamera = blocks.camera;
        var oldHit = blocks.cameraHitResult;
        var oldLevel = blocks.level;
        if (buffers == null) buffers = MultiBufferSource.immediate(new BufferBuilder(256 * 1024));

        LENS.configure(level, observer, pose, tick);
        target = output;
        try {
            entities.prepare(level, LENS, null);
            blocks.prepare(level, LENS, null);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.setInverseViewRotationMatrix(new Matrix3f().rotation(pose.orientation()));
            RenderSystem.getModelViewStack().setIdentity();
            RenderSystem.applyModelViewMatrix();
            if (level.effects().constantAmbientLight()) Lighting.setupNetherLevel(rotation);
            else Lighting.setupLevel(rotation);

            Vec3 sky = level.getSkyColor(eye, tick);
            if (!level.dimensionType().hasSkyLight())
                sky = Vec3.fromRGB24(level.getBiome(LENS.getBlockPosition()).value().getFogColor());
            output.setClearColor((float) sky.x, (float) sky.y, (float) sky.z, 1);
            output.clear(Minecraft.ON_OSX);
            output.bindWrite(true);
            RenderSystem.setShaderFogColor((float) sky.x, (float) sky.y, (float) sky.z);
            RenderSystem.setShaderFogStart(distance * .8f);
            RenderSystem.setShaderFogEnd(distance);
            RenderSystem.setShaderFogShape(FogShape.SPHERE);

            var terrain = ClientCameraTerrain.visible(level, eye, distance, frustum);
            terrain.draw(rotation, projection, false);
            for (Entity entity : level.entitiesForRendering()) {
                if (entity.isRemoved() || !entities.shouldRender(entity, frustum, eye.x, eye.y, eye.z)) continue;
                double x = Mth.lerp(tick, entity.xOld, entity.getX()) - eye.x;
                double y = Mth.lerp(tick, entity.yOld, entity.getY()) - eye.y;
                double z = Mth.lerp(tick, entity.zOld, entity.getZ()) - eye.z;
                entities.render(entity, x, y, z, Mth.rotLerp(tick, entity.yRotO, entity.getYRot()), tick,
                    view, buffers, entities.getPackedLightCoords(entity, tick));
            }
            for (var be : terrain.blockEntities()) {
                if (be.isRemoved() || !frustum.isVisible(be.getRenderBoundingBox())) continue;
                var pos = be.getBlockPos();
                view.pushPose();
                view.translate(pos.getX() - eye.x, pos.getY() - eye.y, pos.getZ() - eye.z);
                blocks.render(be, tick, view, buffers);
                view.popPose();
            }
            buffers.endBatch();
            terrain.draw(rotation, projection, true);
            SpotlightRenderer.renderBeams(LENS, tick, view, frustum, buffers);
        } finally {
            target = null;
            entities.camera = oldCamera;
            entities.crosshairPickEntity = oldPick;
            entities.overrideCameraOrientation(oldOrientation);
            blocks.prepare(oldLevel, oldBlockCamera, oldHit);
            LENS.reset();
        }
    }

    private static final class Lens extends Camera {
        void configure(ClientLevel level, Marker observer, ClientCameraSources.CameraPose pose, float tick) {
            setup(level, observer, false, false, tick);
            setPosition(pose.position());
            // 1.20 Camera's local forward is +Z. Our projection looks along -Z.
            Quaternionf basis = new Quaternionf(pose.orientation()).rotateY((float) Math.PI);
            Vector3f look = basis.transform(new Vector3f(0, 0, 1));
            setRotation((float) Math.toDegrees(Math.atan2(-look.x, look.z)),
                (float) -Math.toDegrees(Math.asin(Mth.clamp(look.y, -1, 1))));
            rotation().set(basis);
            getLookVector().set(look);
            getLeftVector().set(1, 0, 0).rotate(basis);
            getUpVector().set(0, 1, 0).rotate(basis);
        }
    }

    /** One scope for the whole batch. Save the real matrices, not RenderSystem's shared backup slot. */
    static final class State implements AutoCloseable {
        private final Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        private final Matrix3f inverse = new Matrix3f(RenderSystem.getInverseViewRotationMatrix());
        private final VertexSorting sorting = RenderSystem.getVertexSorting();
        private final ShaderInstance shader = RenderSystem.getShader();
        private final int texture = RenderSystem.getShaderTexture(0);
        private final int overlay = RenderSystem.getShaderTexture(1);
        private final float[] color = RenderSystem.getShaderColor().clone();
        private final float[] fog = RenderSystem.getShaderFogColor().clone();
        private final float start = RenderSystem.getShaderFogStart();
        private final float end = RenderSystem.getShaderFogEnd();
        private final FogShape shape = RenderSystem.getShaderFogShape();
        private final boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        private final boolean write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        private final boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);

        State() {
            RenderSystem.getModelViewStack().pushPose();
        }

        @Override public void close() {
            RenderSystem.getModelViewStack().popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setInverseViewRotationMatrix(inverse);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShaderTexture(1, overlay);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShaderFogColor(fog[0], fog[1], fog[2], fog[3]);
            RenderSystem.setShaderFogStart(start);
            RenderSystem.setShaderFogEnd(end);
            RenderSystem.setShaderFogShape(shape);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(write);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        }
    }
}
