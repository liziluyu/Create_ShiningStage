package com.shiningstage.create_shining_stage.set_top_box;

import net.minecraft.util.Mth;

import java.io.IOException;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.ExecutorService;

import org.jcodec.codecs.h264.H264Decoder;
import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Picture;

final class JCodecDecoder implements AvcDecoder {
    private final Mp4Video input;
    private final H264Decoder decoder = new H264Decoder();
    private final PriorityQueue<YuvFrame> pending = new PriorityQueue<>(Comparator.comparingLong(YuvFrame::timeMs));
    private final int lookAhead;
    private YuvFrame previous;
    private boolean ended;

    JCodecDecoder(Mp4Video input) {
        this.input = input;
        // Reorder B-frames by presentation time without an unbounded queue of full-size pictures.
        int bytes = input.codedWidth * input.codedHeight * 3 / 2;
        lookAhead = Mth.clamp((48 * 1024 * 1024) / bytes - 1, 2, 6);
    }

    @Override public void close() {
        // JCodec 0.2.5 creates a private fixed pool for multi-slice streams but has no close API.
        // A new decoder is created on seek, so leaving those pools alive leaks threads per seek.
        try {
            var pool = H264Decoder.class.getDeclaredField("tp");
            if (pool.trySetAccessible() && pool.get(decoder) instanceof ExecutorService executor)
                executor.shutdownNow();
        } catch (ReflectiveOperationException | SecurityException ignored) {
            // A different compatible library may manage its own worker lifecycle.
        }
    }

    @Override public YuvFrame read() throws IOException {
        while (!ended && pending.size() <= lookAhead) {
            var packet = input.next();
            if (packet == null) {
                ended = true;
                break;
            }
            byte[][] planes = previous == null
                ? Picture.create(input.codedWidth, input.codedHeight, ColorSpace.YUV420).getData()
                : new byte[][] {previous.luma(), previous.u(), previous.v()};
            previous = null;
            var picture = decoder.decodeFrame(packet.getData(), planes);
            if (picture == null) continue;
            if (picture.getWidth() != input.codedWidth || picture.getHeight() != input.codedHeight
                || picture.getCroppedWidth() != input.width || picture.getCroppedHeight() != input.height)
                throw new IOException("Unexpected AVC format change");
            pending.add(new YuvFrame(Math.round(packet.getPtsD() * 1000), input.width, input.height,
                picture.getWidth(), picture.getStartX(), picture.getStartY(), planes[0], planes[1], planes[2], 0));
        }
        previous = pending.poll();
        return previous;
    }
}
