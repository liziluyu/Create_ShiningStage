package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

import org.jcodec.codecs.h264.H264Utils;
import org.jcodec.codecs.h264.io.model.SeqParameterSet;
import org.jcodec.common.Codec;
import org.jcodec.common.model.Size;
import org.jcodec.containers.mp4.MP4Packet;
import org.jcodec.containers.mp4.boxes.SampleSizesBox;
import org.jcodec.containers.mp4.demuxer.MP4Demuxer;
import org.jcodec.containers.mp4.demuxer.MP4DemuxerTrack;

/** A seekable H.264 track supplying Annex B access units to either decoder. */
abstract class Mp4Video {
    final long durationMs;
    final double frameRate;
    final int width, height, codedWidth, codedHeight;

    Mp4Video(ByteBuffer parameters, long durationMs, double frameRate) throws IOException {
        this.durationMs = durationMs;
        this.frameRate = frameRate;
        if (durationMs <= 0 || durationMs > VideoState.MAX_DURATION) throw new IOException("Unsupported duration");
        var headers = H264Utils.getRawSPS(parameters);
        if (headers.isEmpty()) throw new IOException("Missing H.264 sequence parameters");
        SeqParameterSet sps = H264Utils.readSPS(headers.get(0));
        codedWidth = Math.multiplyExact(sps.picWidthInMbsMinus1 + 1, 16);
        codedHeight = Math.multiplyExact(SeqParameterSet.getPicHeightInMbs(sps), 16);
        Size visible = H264Utils.getPicSize(sps);
        width = visible.getWidth();
        height = visible.getHeight();
        if (codedWidth > 4096 || codedHeight > 4096 || (long) codedWidth * codedHeight > 4096L * 2304
            || width < 2 || height < 2 || width > codedWidth || height > codedHeight
            || sps.bitDepthLumaMinus8 != 0 || sps.bitDepthChromaMinus8 != 0)
            throw new IOException("Unsupported H.264 dimensions or depth");
    }

    static Mp4Video open(VideoChannel channel) throws IOException {
        if (channel.dashFrameRate() > 0) return new DashVideo(channel);
        checkBoxes(channel);
        var demuxer = MP4Demuxer.createMP4Demuxer(channel);
        if (!(demuxer.getVideoTrack() instanceof MP4DemuxerTrack video) || video.getFrameCount() <= 0)
            throw new IOException("No MP4 video track");
        var meta = video.getMeta();
        if (meta.getCodec() != Codec.H264 || meta.getCodecPrivate() == null)
            throw new IOException("Expected H.264 video");
        return new ProgressiveVideo(video, meta.getCodecPrivate(), meta.getTotalDuration(), meta.getTotalFrames(),
            meta.getSeekFrames());
    }

    abstract void seek(long timeMs) throws IOException;
    abstract boolean canSkipTo(long timeMs);
    abstract MP4Packet next() throws IOException;

    static void checkBoxes(VideoChannel channel) throws IOException {
        long length = channel.size(), offset = 0;
        ByteBuffer header = ByteBuffer.allocate(16);
        boolean movie = false;
        for (int count = 0; offset < length; count++) {
            if (count >= 1024) throw new IOException("Excessive MP4 box count");
            channel.setPosition(offset);
            if (channel.read(header.clear()) < 8) throw new IOException("Truncated MP4 header");
            header.flip();
            long size = Integer.toUnsignedLong(header.getInt());
            int type = header.getInt();
            int minimum = size == 1 ? 16 : 8;
            if (size == 1) size = header.getLong();
            if (size < minimum || size > length - offset) throw new IOException("Invalid MP4 box");
            if (type == 0x6d6f6f76 || type == 0x66747970) { // moov or ftyp
                if (size > 16 * 1024 * 1024) throw new IOException("Oversized MP4 metadata");
                if (type == 0x6d6f6f76) movie = true;
            }
            offset += size;
        }
        if (!movie) throw new IOException("Missing MP4 metadata");
        channel.setPosition(0);
    }
}

final class ProgressiveVideo extends Mp4Video {
    private final MP4DemuxerTrack track;
    private final int[] keyFrames;
    private final ByteBuffer compressed;
    private final int frameCount;

    ProgressiveVideo(MP4DemuxerTrack video, ByteBuffer headers, double seconds, int frames, int[] keys) throws IOException {
        super(headers, Math.round(seconds * 1000), frames / seconds);
        track = video;
        frameCount = frames;
        keyFrames = keys;
        SampleSizesBox sizes = video.getBox().getStsz();
        int max = 0;
        for (int bytes : sizes.getSizes()) {
            if (bytes < 1 || bytes > 16 * 1024 * 1024) throw new IOException("Invalid video sample size");
            max = Math.max(max, bytes);
        }
        compressed = ByteBuffer.allocate(max);
    }

    private int keyFrame(long timeMs) {
        int index = (int) Math.max(0L, Math.min(track.pts2Sample(timeMs, 1000), frameCount - 1L));
        if (keyFrames != null && keyFrames.length > 0) {
            int i = Arrays.binarySearch(keyFrames, index);
            index = keyFrames[i < 0 ? Math.max(0, -i - 2) : i];
        }
        return index;
    }

    @Override void seek(long timeMs) throws IOException {
        if (!track.gotoFrame(keyFrame(timeMs))) throw new IOException("Cannot seek MP4 track");
    }

    @Override boolean canSkipTo(long timeMs) {
        return keyFrame(timeMs) > track.getCurFrame();
    }

    @Override MP4Packet next() throws IOException {
        return track.getNextFrame(compressed.clear());
    }
}
