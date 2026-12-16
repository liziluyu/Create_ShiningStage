package com.shiningstage.create_shining_stage.set_top_box;

import java.nio.ByteBuffer;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.shiningstage.create_shining_stage.monitor.MonitorRenderTypes;
import com.shiningstage.create_shining_stage.monitor.MonitorResolution.AllocationSize;
import net.minecraft.client.renderer.RenderType;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.system.MemoryUtil;

/** One nearest-filtered, letterboxed texture for each distinct wall size. */
final class VideoSurface implements AutoCloseable {
    final AllocationSize size;
    final RenderType type;
    private final int texture;
    private final ByteBuffer pixels;
    private int contentWidth, contentHeight;
    boolean ready;

    VideoSurface(AllocationSize size) {
        this.size = size;
        texture = TextureUtil.generateTextureId();
        int previous = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        try {
            TextureUtil.prepareImage(texture, size.width(), size.height());
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
            type = MonitorRenderTypes.createScreenType(() -> texture);
            pixels = MemoryUtil.memCalloc(size.width() * size.height() * 3);
        } catch (RuntimeException | Error failure) {
            TextureUtil.releaseTextureId(texture);
            throw failure;
        } finally {
            RenderSystem.bindTexture(previous);
        }
    }

    void upload(VideoDecoder.Frame frame) {
        double scale = Math.min((double) size.width() / frame.width(), (double) size.height() / frame.height());
        int w = Math.max(1, (int) Math.round(frame.width() * scale));
        int h = Math.max(1, (int) Math.round(frame.height() * scale));
        int dx = (size.width() - w) / 2, dy = (size.height() - h) / 2;
        if (w != contentWidth || h != contentHeight) {
            if (contentWidth != 0) MemoryUtil.memSet(pixels, 0);
            contentWidth = w;
            contentHeight = h;
        }
        byte[] rgb = frame.rgb();
        // The largest wall normally receives a single bulk copy. Only other sizes need resampling.
        if (frame.width() == w && frame.height() == h && w == size.width()) {
            pixels.put(3 * dy * w, rgb, 0, rgb.length);
        } else {
            for (int y = 0; y < h; y++) {
                int row = (int) ((long) y * frame.height() / h) * frame.width();
                int dst = 3 * ((y + dy) * size.width() + dx);
                if (frame.width() == w) {
                    pixels.put(dst, rgb, row * 3, w * 3);
                    continue;
                }
                for (int x = 0; x < w; x++) {
                    int p = 3 * (row + (int) ((long) x * frame.width() / w));
                    pixels.put(dst++, rgb[p]).put(dst++, rgb[p + 1]).put(dst++, rgb[p + 2]);
                }
            }
        }
        int previous = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int alignment = GL11C.glGetInteger(GL11C.GL_UNPACK_ALIGNMENT);
        int rowLength = GL11C.glGetInteger(GL11C.GL_UNPACK_ROW_LENGTH);
        int skipRows = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_ROWS);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_PIXELS);
        try {
            RenderSystem.bindTexture(texture);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, 1);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, 0);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, 0);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
            GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, size.width(), size.height(),
                GL11C.GL_RGB, GL11C.GL_UNSIGNED_BYTE, pixels);
            ready = true;
        } finally {
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, alignment);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, rowLength);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, skipRows);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, skipPixels);
            RenderSystem.bindTexture(previous);
        }
    }

    @Override public void close() {
        TextureUtil.releaseTextureId(texture);
        MemoryUtil.memFree(pixels);
    }
}
