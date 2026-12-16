package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

import org.jcodec.codecs.aac.AACUtils;
import org.jcodec.codecs.h264.H264Utils;
import org.jcodec.common.model.Packet.FrameType;
import org.jcodec.containers.mp4.MP4Packet;
import org.jcodec.containers.mp4.MP4Util;
import org.jcodec.containers.mp4.boxes.MovieBox;
import org.jcodec.containers.mp4.boxes.SegmentIndexBox;
import org.jcodec.containers.mp4.boxes.TrackFragmentHeaderBox;
import org.jcodec.containers.mp4.boxes.TrunBox;
import org.jcodec.containers.mp4.boxes.VideoSampleEntry;

/** Shared SegmentBase reader. Each channel holds either AVC video or AAC audio. */
final class DashTrack {
    private record Index(ByteBuffer headers, int track, int scale, long[] times, long[] offsets, long duration) {}

    private final VideoChannel channel;
    private final Index index;
    private int segment, sample;
    private long nextBox, dataEnd, dts, frame;
    private TrackFragmentHeaderBox defaults;
    private TrunBox run;
    private ByteBuffer buffer = ByteBuffer.allocate(0);

    private final boolean audio;

    DashTrack(VideoChannel channel, boolean audio) throws IOException {
        this.channel = channel;
        this.audio = audio;
        index = readIndex(channel, audio);
    }

    ByteBuffer config() { return index.headers.duplicate(); }
    long durationMs() { return index.duration; }

    private static MP4Util.Atom atom(VideoChannel channel, long pos, long end) throws IOException {
        if (pos < 0 || end - pos < 8) throw new IOException("Missing fragment box");
        var atom = MP4Util.atom(channel.setPosition(pos));
        if (atom == null || atom.getHeader().getBodySize() < 0 || atom.getHeader().getSize() > end - pos)
            throw new IOException("Invalid fragment box");
        return atom;
    }

    private static Index readIndex(VideoChannel channel, boolean audio) throws IOException {
        MovieBox movie = null;
        long offset = 0;
        for (int i = 0; i < 16; i++) {
            var atom = atom(channel, offset, channel.size());
            var header = atom.getHeader();
            offset += header.getSize();
            if (offset > 4 * 1024 * 1024) throw new IOException("Oversized DASH initialization");
            if ("moov".equals(header.getFourcc())) movie = (MovieBox) atom.parseBox(channel);
            if (!"sidx".equals(header.getFourcc()) || movie == null) continue;
            var track = audio ? movie.getAudioTracks().stream().findFirst().orElse(null) : movie.getVideoTrack();
            if (track == null || track.getTimescale() <= 0 || track.getSampleEntries().length != 1)
                throw new IOException("Invalid DASH track");
            var entry = track.getSampleEntries()[0];
            ByteBuffer config;
            if (audio && "mp4a".equals(entry.getFourcc())) {
                config = AACUtils.getCodecPrivate(entry);
                if (config == null || config.remaining() < 2) throw new IOException("Missing AAC configuration");
            } else if (!audio && entry instanceof VideoSampleEntry video && "avc1".equals(entry.getFourcc())) {
                var avc = H264Utils.parseAVCC(video);
                if (avc.getNalLengthSize() != 4) throw new IOException("Unsupported AVC length prefix");
                config = H264Utils.avcCToAnnexB(avc);
            } else throw new IOException("Unsupported DASH track");
            var sidx = (SegmentIndexBox) atom.parseBox(channel);
            if (sidx.timescale <= 0 || sidx.first_offset < 0 || sidx.reference_count == 0)
                throw new IOException("Invalid segment index");
            long[] offsets = new long[sidx.reference_count + 1];
            long[] times = new long[sidx.reference_count];
            offsets[0] = Math.addExact(offset, sidx.first_offset);
            long ticks = 0;
            for (int n = 0; n < times.length; n++) {
                var ref = sidx.references[n];
                if (ref.reference_type || ref.subsegment_duration <= 0 || ref.referenced_size < 8
                        || ref.referenced_size > channel.size() - offsets[n])
                    throw new IOException("Invalid segment reference");
                offsets[n + 1] = offsets[n] + ref.referenced_size;
                times[n] = Math.round(ticks * 1000.0 / sidx.timescale);
                ticks += ref.subsegment_duration;
            }
            return new Index(config, track.getTrackHeader().getTrackId(),
                track.getTimescale(), times, offsets, Math.round(ticks * 1000.0 / sidx.timescale));
        }
        throw new IOException("Missing DASH index");
    }

    private int segmentAt(long ms) {
        int n = Arrays.binarySearch(index.times, ms);
        return n < 0 ? Math.max(0, -n - 2) : n;
    }

    void seek(long timeMs) {
        segment = segmentAt(timeMs);
        nextBox = index.offsets[segment];
        run = null;
        frame = 0;
    }

    boolean canSkipTo(long timeMs) { return segmentAt(timeMs) > segment; }

    // Select a bounded slice without letting an unvalidated trun count drive JCodec allocations.
    private static ByteBuffer child(ByteBuffer parent, int type) throws IOException {
        ByteBuffer boxes = parent.duplicate();
        while (boxes.remaining() >= 8) {
            int size = boxes.getInt(), kind = boxes.getInt();
            if (size < 8 || size - 8 > boxes.remaining()) throw new IOException("Invalid fragment child");
            if (kind == type) return boxes.slice(boxes.position(), size - 8);
            boxes.position(boxes.position() + size - 8);
        }
        throw new IOException("Missing fragment metadata");
    }

    private boolean loadRun() throws IOException {
        if (nextBox == index.offsets[segment + 1]) {
            if (++segment == index.times.length) return false;
        }
        long end = index.offsets[segment + 1];
        boolean first = nextBox == index.offsets[segment];
        for (int i = 0; i < 8; i++) {
            long pos = nextBox;
            var atom = atom(channel, pos, end);
            var header = atom.getHeader();
            nextBox += header.getSize();
            if (!"moof".equals(header.getFourcc())) continue;
            if (header.getBodySize() > 1024 * 1024) throw new IOException("Oversized fragment metadata");
            ByteBuffer body = ByteBuffer.allocate((int) header.getBodySize());
            channel.setPosition(pos + header.headerSize()).read(body);
            ByteBuffer traf = child(body.flip(), 0x74726166); // traf
            defaults = TrackFragmentHeaderBox.createTrackFragmentHeaderBox();
            defaults.parse(child(traf, 0x74666864)); // tfhd
            ByteBuffer table = child(traf, 0x7472756e); // trun
            int count = table.getInt(4);
            if (count < 1 || count > 65536 || defaults.getTrackId() != index.track)
                throw new IOException("Unsupported fragment track or sample count");
            run = TrunBox.createTrunBox();
            run.parse(table);
            var media = atom(channel, nextBox, end).getHeader();
            if (!"mdat".equals(media.getFourcc())) throw new IOException("Missing fragment media");
            long start = nextBox + media.headerSize();
            long base = defaults.isBaseDataOffsetAvailable() ? defaults.getBaseDataOffset() : pos;
            long offset = run.isDataOffsetAvailable() ? Math.addExact(base, run.getDataOffset()) : start;
            nextBox += media.getSize();
            dataEnd = nextBox;
            if (offset < start || offset >= dataEnd) throw new IOException("Invalid fragment offset");
            channel.setPosition(offset);
            sample = 0;
            // sidx times are presentation times. Account for initial B-frame reorder delay.
            if (first) dts = Math.round(index.times[segment] * index.scale / 1000.0) - compositionOffset();
            return true;
        }
        throw new IOException("Missing movie fragment");
    }

    private long compositionOffset() {
        return run.isSampleCompositionOffsetAvailable() ? run.getSampleCompositionOffsets()[sample] : 0;
    }

    MP4Packet next() throws IOException {
        if ((run == null || sample == run.getSampleCount()) && !loadRun()) return null;
        long size = run.isSampleSizeAvailable() ? run.getSampleSize(sample) : defaults.getDefaultSampleSize();
        long duration = run.isSampleDurationAvailable() ? run.getSampleDuration(sample) : defaults.getDefaultSampleDuration();
        if (duration <= 0 || size < (audio ? 1 : 5) || size > (audio ? 65536 : 16 * 1024 * 1024) || size > dataEnd - channel.position())
            throw new IOException("Invalid fragment sample");
        int prefix = !audio && sample == 0 ? index.headers.remaining() : 0;
        int bytes = prefix + (int) size;
        if (buffer.capacity() < bytes) buffer = ByteBuffer.allocate(bytes);
        buffer.clear().limit(bytes);
        if (prefix > 0) buffer.put(index.headers.duplicate());
        if (channel.read(buffer) != size) throw new IOException("Incomplete DASH sample");
        buffer.flip();
        // Convert the four-byte NAL lengths in-place, leaving any SPS/PPS prefix intact.
        for (int p = prefix; !audio && p < bytes;) {
            int length = buffer.getInt(p);
            if (length < 1 || length > bytes - p - 4) throw new IOException("Invalid AVC unit");
            buffer.putInt(p, 1);
            p += 4 + length;
        }
        long pts = dts + compositionOffset();
        dts += duration;
        FrameType type = sample++ == 0 ? FrameType.KEY : FrameType.INTER;
        return MP4Packet.createMP4Packet(buffer, pts, index.scale, duration, frame++, type, null, 0, pts, 0);
    }
}
