package com.shiningstage.create_shining_stage.camera;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.lighting.BlockLightEngine;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL15;

/** A camera terrain layer's optional lightmap attribute. Geometry and triangle order stay static. */
final class CameraTerrainLight {
    private static final int SIDE = 18; // One cell of neighbour light on either side of a section.
    private static final int PLANE = SIDE * SIDE;
    private static final int BLEND_X = 1 << 13;
    private static final int BLEND_Y = 1 << 14;
    private static final int BLEND_Z = 1 << 15;

    // Shared scratch space, only accessed on the render thread.
    private static final byte[] values = new byte[PLANE * SIDE];
    private static final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
    private static ByteBuffer upload;

    private final VertexBuffer geometry;
    private final int lightAttribute;
    private final int[] samples;
    private int lightBuffer;
    private boolean lit;

    CameraTerrainLight(VertexBuffer geometry, BufferBuilder.RenderedBuffer data) {
        this.geometry = geometry;
        var format = data.drawState().format();
        var elements = format.getElements();
        lightAttribute = elements.indexOf(DefaultVertexFormat.ELEMENT_UV2);
        int light = format.getOffset(lightAttribute);
        int normal = format.getOffset(elements.indexOf(DefaultVertexFormat.ELEMENT_NORMAL));
        ByteBuffer vertices = data.vertexBuffer().order(ByteOrder.nativeOrder());
        samples = new int[data.drawState().vertexCount()];
        for (int i = 0, p = vertices.position(); i < samples.length; i++, p += format.getVertexSize()) {
            // Sample just outside the face. An integer coordinate on a tangent axis borders two cells.
            float x = vertices.getFloat(p) + vertices.get(p + normal) / 12700f;
            float y = vertices.getFloat(p + 4) + vertices.get(p + normal + 1) / 12700f;
            float z = vertices.getFloat(p + 8) + vertices.get(p + normal + 2) / 12700f;
            int ix = Mth.clamp(Mth.floor(x), -1, 16);
            int iy = Mth.clamp(Mth.floor(y), -1, 16);
            int iz = Mth.clamp(Mth.floor(z), -1, 16);
            int sample = (ix + 1) + (iy + 1) * SIDE + (iz + 1) * PLANE;
            if (x == ix && ix >= 0) sample |= BLEND_X;
            if (y == iy && iy >= 0) sample |= BLEND_Y;
            if (z == iz && iz >= 0) sample |= BLEND_Z;
            int block = vertices.getShort(p + light) & 255;
            int sky = vertices.getShort(p + light + 2) & 255;
            samples[i] = (sample << 16) | (sky << 8) | block;
        }
    }

    int sampleBytes() {
        return samples.length * Integer.BYTES;
    }

    /** Returns the additional GPU allocation to charge to the mesh LRU, only on first use. */
    int refresh(SectionPos section, @Nullable BlockLightEngine overlay) {
        if (overlay == null && !lit) return 0;
        if (upload == null || upload.capacity() < sampleBytes())
            upload = BufferUtils.createByteBuffer(sampleBytes());
        upload.clear();
        if (overlay != null) Arrays.fill(values, (byte) -1);
        boolean changed = false;
        for (int packed : samples) {
            int block = packed & 255;
            int stage = overlay == null ? 0 : sample(section, overlay, packed >>> 16) << 4;
            if (stage > block) changed = true;
            upload.putShort((short) Math.max(block, stage));
            upload.putShort((short) ((packed >>> 8) & 255));
        }
        if (!lit && !changed) return 0;
        upload.flip();
        boolean allocate = lightBuffer == 0;
        if (allocate) lightBuffer = GlStateManager._glGenBuffers();
        geometry.bind();
        try {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, lightBuffer);
            GlStateManager._glBufferData(GL15.GL_ARRAY_BUFFER, upload, GL15.GL_DYNAMIC_DRAW);
            // This VAO belongs only to this camera mesh. All other attributes still use the static VBO.
            if (allocate) DefaultVertexFormat.ELEMENT_UV2.setupBufferState(lightAttribute, 0, Integer.BYTES);
        } finally {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            VertexBuffer.unbind();
        }
        lit = changed;
        return allocate ? sampleBytes() : 0;
    }

    private static int sample(SectionPos section, BlockLightEngine overlay, int key) {
        int index = key & (BLEND_X - 1);
        int dx = (key & BLEND_X) == 0 ? 0 : 1;
        int dy = (key & BLEND_Y) == 0 ? 0 : SIDE;
        int dz = (key & BLEND_Z) == 0 ? 0 : PLANE;
        int sum = 0;
        int count = 0;
        for (int z = 0; z <= dz; z += PLANE)
            for (int y = 0; y <= dy; y += SIDE)
                for (int x = 0; x <= dx; x++) {
                    int i = index - x - y - z;
                    if (values[i] < 0) {
                        cell.set(section.minBlockX() + i % SIDE - 1,
                            section.minBlockY() + i / SIDE % SIDE - 1,
                            section.minBlockZ() + i / PLANE - 1);
                        values[i] = (byte) overlay.getLightValue(cell);
                    }
                    sum += values[i];
                    count++;
                }
        return (sum + count / 2) / count;
    }

    void close() {
        if (lightBuffer != 0) GlStateManager._glDeleteBuffers(lightBuffer);
        lightBuffer = 0;
    }

    static void releaseScratch() {
        upload = null;
    }
}
