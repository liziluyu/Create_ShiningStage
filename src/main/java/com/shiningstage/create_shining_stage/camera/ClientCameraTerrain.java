package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.minecraftforge.client.model.data.ModelData;

import org.joml.Matrix4f;

/**
 * Camera-owned meshes shared between lenses and resolutions. This path never calls the player
 * terrain renderer, so it works even when Embeddium has replaced the vanilla chunk dispatcher.
 * Build only on the render thread (mod models and model data can consult the live level).
 */
public final class ClientCameraTerrain {
    private static final int BUILDS_PER_FRAME = 6;
    private static final long MAX_BYTES = 128L << 20;
    private static final Map<Long, Mesh> MESHES = new HashMap<>();
    private static final Map<RenderType, BufferBuilder> BUILDERS = new IdentityHashMap<>();
    // Oculus checks BLOCK by identity both when building vertices and when setting up the VAO.
    // A private format keeps the vanilla stride at both steps, including across shader toggles.
    private static final VertexFormat CAMERA_BLOCK = new VertexFormat(DefaultVertexFormat.BLOCK.getElementMapping());
    private static long bytes;
    private static long frame;
    private static int remaining;
    private static long deadline;

    private ClientCameraTerrain() {}

    static void retainSources(Collection<CameraSourceKey> sources) {
        frame++;
        remaining = BUILDS_PER_FRAME;
        deadline = 0;
        if (MESHES.isEmpty()) return;
        // A mesh can be reused between 20 Hz captures and by another camera in the same area.
        MESHES.values().removeIf(mesh -> {
            if (!sources.isEmpty() && frame - mesh.lastUsed <= 120) return false;
            mesh.close();
            return true;
        });
        if (bytes > MAX_BYTES) {
            // Retire old views before dropping nearby sections. Hash iteration would repeatedly
            // evict the same visible mesh as soon as it was rebuilt.
            List<Mesh> oldest = new ArrayList<>(MESHES.values());
            oldest.sort(Comparator.comparingLong((Mesh m) -> m.lastUsed)
                .thenComparingDouble(m -> -m.distance));
            for (Mesh mesh : oldest) {
                if (bytes <= MAX_BYTES) break;
                MESHES.remove(mesh.pos.asLong());
                mesh.close();
            }
        }
    }

    public static void release() {
        MESHES.values().forEach(Mesh::close);
        MESHES.clear();
        BUILDERS.clear();
    }

    public static void areaChanged(int x, int y, int z, int x2, int y2, int z2) {
        if (!RenderSystem.isOnRenderThread()) {
            Minecraft.getInstance().execute(() -> areaChanged(x, y, z, x2, y2, z2));
            return;
        }
        if (MESHES.isEmpty()) return;
        for (int sx = x >> 4; sx <= x2 >> 4; sx++)
            for (int sy = y >> 4; sy <= y2 >> 4; sy++)
                for (int sz = z >> 4; sz <= z2 >> 4; sz++)
                    sectionChanged(sx, sy, sz, false);
    }

    public static void sectionChanged(int x, int y, int z, boolean important) {
        if (!RenderSystem.isOnRenderThread()) {
            Minecraft.getInstance().execute(() -> sectionChanged(x, y, z, important));
            return;
        }
        if (MESHES.isEmpty()) return;
        Mesh mesh = MESHES.get(SectionPos.asLong(x, y, z));
        if (mesh != null) mesh.dirty = true;
    }

    public static void chunkChanged(ChunkPos chunk) {
        if (MESHES.isEmpty()) return;
        for (Mesh mesh : MESHES.values()) {
            if (Math.abs(mesh.pos.x() - chunk.x) <= 1 && Math.abs(mesh.pos.z() - chunk.z) <= 1)
                mesh.dirty = true;
        }
    }

    public static void chunkRemoved(ClientLevel level, ChunkPos chunk) {
        if (level != Minecraft.getInstance().level) return;
        for (int y = level.getMinSection(); y < level.getMaxSection(); y++) {
            Mesh removed = MESHES.remove(SectionPos.asLong(chunk.x, y, chunk.z));
            if (removed != null) removed.close();
        }
        chunkChanged(chunk);
    }

    private record Candidate(SectionPos pos, LevelChunk chunk, LevelChunkSection section, double distance) {}

    static Visible visible(ClientLevel level, Vec3 eye, int distance, Frustum frustum) {
        List<Candidate> sections = new ArrayList<>();
        List<BlockEntity> blockEntities = new ArrayList<>();
        int min = Math.max(level.getMinSection(), SectionPos.blockToSectionCoord(eye.y - distance));
        int max = Math.min(level.getMaxSection() - 1, SectionPos.blockToSectionCoord(eye.y + distance));
        for (int x = SectionPos.blockToSectionCoord(eye.x - distance); x <= SectionPos.blockToSectionCoord(eye.x + distance); x++) {
            for (int z = SectionPos.blockToSectionCoord(eye.z - distance); z <= SectionPos.blockToSectionCoord(eye.z + distance); z++) {
                LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                blockEntities.addAll(chunk.getBlockEntities().values());
                for (int y = min; y <= max; y++) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(y));
                    if (section.hasOnlyAir()) continue;
                    SectionPos pos = SectionPos.of(x, y, z);
                    AABB box = new AABB(pos.minBlockX(), pos.minBlockY(), pos.minBlockZ(),
                        pos.minBlockX() + 16, pos.minBlockY() + 16, pos.minBlockZ() + 16);
                    double d = box.distanceToSqr(eye);
                    if (d <= (double) distance * distance && frustum.isVisible(box))
                        sections.add(new Candidate(pos, chunk, section, d));
                }
            }
        }
        sections.sort(Comparator.comparingDouble(Candidate::distance));
        List<Mesh> visible = new ArrayList<>();
        int built = 0;
        for (Candidate candidate : sections) {
            long key = candidate.pos.asLong();
            Mesh mesh = MESHES.get(key);
            if (mesh != null && mesh.section != candidate.section) {
                MESHES.remove(key).close();
                mesh = null;
            }
            // Give a second camera a chance even if the first lens spent the time budget.
            if ((mesh == null || mesh.dirty) && remaining > 0 && (built == 0 || System.nanoTime() < deadline)) {
                if (deadline == 0) deadline = System.nanoTime() + 3_000_000;
                remaining--;
                built++;
                if (mesh != null) mesh.close();
                mesh = new Mesh(candidate.pos, candidate.section);
                MESHES.put(key, mesh);
                mesh.build(level, candidate.chunk, eye);
            }
            if (mesh != null) {
                mesh.distance = mesh.lastUsed == frame ? Math.min(mesh.distance, candidate.distance) : candidate.distance;
                mesh.lastUsed = frame;
                visible.add(mesh);
            }
        }
        return new Visible(eye, visible, blockEntities);
    }

    record Visible(Vec3 eye, List<Mesh> meshes, List<BlockEntity> blockEntities) {
        void draw(Matrix4f rotation, Matrix4f projection, boolean translucent) {
            for (RenderType layer : RenderType.chunkBufferLayers()) {
                if (translucent != (layer == RenderType.translucent() || layer == RenderType.tripwire())) continue;
                if (meshes.stream().noneMatch(mesh -> mesh.buffers.containsKey(layer))) continue;
                layer.setupRenderState();
                try {
                    var shader = RenderSystem.getShader();
                    if (shader == null) continue;
                    // Like LevelRenderer, bind textures and common uniforms once per terrain layer.
                    var offset = shader.CHUNK_OFFSET;
                    Matrix4f model = offset == null ? new Matrix4f() : null;
                    try {
                        if (offset != null) applyLayerShader(shader, rotation, projection);
                        for (int i = 0; i < meshes.size(); i++) {
                            Mesh mesh = meshes.get(translucent ? meshes.size() - i - 1 : i);
                            VertexBuffer buffer = mesh.buffers.get(layer);
                            if (buffer == null) continue;
                            SectionPos pos = mesh.pos;
                            float x = (float) (pos.minBlockX() - eye.x);
                            float y = (float) (pos.minBlockY() - eye.y);
                            float z = (float) (pos.minBlockZ() - eye.z);
                            buffer.bind();
                            if (offset == null) {
                                buffer.drawWithShader(model.set(rotation).translate(x, y, z), projection, shader);
                            } else {
                                offset.set(x, y, z);
                                offset.upload();
                                buffer.draw();
                            }
                        }
                    } finally {
                        if (offset != null) {
                            offset.set(0f, 0f, 0f);
                            shader.clear();
                        }
                    }
                } finally {
                    VertexBuffer.unbind();
                    layer.clearRenderState();
                }
            }
        }

        private static void applyLayerShader(ShaderInstance shader, Matrix4f rotation, Matrix4f projection) {
            for (int i = 0; i < 12; i++) shader.setSampler("Sampler" + i, RenderSystem.getShaderTexture(i));
            if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(rotation);
            if (shader.PROJECTION_MATRIX != null) shader.PROJECTION_MATRIX.set(projection);
            if (shader.INVERSE_VIEW_ROTATION_MATRIX != null)
                shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
            if (shader.COLOR_MODULATOR != null) shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
            if (shader.GLINT_ALPHA != null) shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
            if (shader.FOG_START != null) shader.FOG_START.set(RenderSystem.getShaderFogStart());
            if (shader.FOG_END != null) shader.FOG_END.set(RenderSystem.getShaderFogEnd());
            if (shader.FOG_COLOR != null) shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
            if (shader.FOG_SHAPE != null) shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
            if (shader.TEXTURE_MATRIX != null) shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
            if (shader.GAME_TIME != null) shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
            RenderSystem.setupShaderLights(shader);
            shader.apply();
        }
    }

    private static final class Mesh {
        final SectionPos pos;
        final LevelChunkSection section;
        final Map<RenderType, VertexBuffer> buffers = new IdentityHashMap<>();
        long size;
        long lastUsed;
        double distance;
        boolean dirty;

        Mesh(SectionPos pos, LevelChunkSection section) {
            this.pos = pos;
            this.section = section;
        }

        void build(ClientLevel level, LevelChunk chunk, Vec3 eye) {
            var renderer = Minecraft.getInstance().getBlockRenderer();
            var modelData = level.getModelDataManager().getAt(chunk.getPos());
            var random = RandomSource.create();
            PoseStack stack = new PoseStack();
            BlockPos.MutableBlockPos point = new BlockPos.MutableBlockPos();
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                var state = section.getBlockState(x, y, z);
                if (state.isAir()) continue;
                point.set(pos.minBlockX() + x, pos.minBlockY() + y, pos.minBlockZ() + z);
                var fluid = state.getFluidState();
                if (!fluid.isEmpty())
                    renderer.renderLiquid(point, level, builder(ItemBlockRenderTypes.getRenderLayer(fluid)), state, fluid);
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                var model = renderer.getBlockModel(state);
                ModelData data = model.getModelData(level, point, state, modelData.getOrDefault(point, ModelData.EMPTY));
                random.setSeed(state.getSeed(point));
                for (RenderType layer : model.getRenderTypes(state, random, data)) {
                    stack.pushPose();
                    stack.translate(x, y, z);
                    renderer.renderBatched(state, point, level, stack, builder(layer), true, random, data, layer);
                    stack.popPose();
                }
            }
            for (var entry : BUILDERS.entrySet()) {
                BufferBuilder builder = entry.getValue();
                if (!builder.building()) continue;
                if (entry.getKey() == RenderType.translucent())
                    builder.setQuadSorting(VertexSorting.byDistance((float) (eye.x - pos.minBlockX()),
                        (float) (eye.y - pos.minBlockY()), (float) (eye.z - pos.minBlockZ())));
                var result = builder.endOrDiscardIfEmpty();
                if (result == null) continue;
                size += result.vertexBuffer().remaining();
                bytes += result.vertexBuffer().remaining();
                VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffers.put(entry.getKey(), buffer);
                buffer.bind();
                try {
                    buffer.upload(result);
                } finally {
                    VertexBuffer.unbind();
                }
            }
        }

        void close() {
            buffers.values().forEach(VertexBuffer::close);
            buffers.clear();
            bytes -= size;
            size = 0;
        }
    }

    private static BufferBuilder builder(RenderType layer) {
        BufferBuilder builder = BUILDERS.computeIfAbsent(layer, ignored -> new BufferBuilder(65536));
        if (!builder.building()) builder.begin(VertexFormat.Mode.QUADS, CAMERA_BLOCK);
        return builder;
    }
}
