package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import net.sourceforge.jaad.aac.SampleBuffer;
import org.jcodec.codecs.aac.AACUtils;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.containers.mp4.demuxer.MP4Demuxer;
import org.jcodec.containers.mp4.demuxer.MP4DemuxerTrack;

/** Raw AAC access units from either container, mixed to positional mono before queuing. */
final class AacTrack {
    record Pcm(long timeMs, int rate, short[] samples) {}

    private final DashTrack dash;
    private final MP4DemuxerTrack mp4;
    private final ByteBuffer storage;
    private final byte[] config;
    private AacLcDecoder decoder;
    private final SampleBuffer output = new SampleBuffer();

    AacTrack(VideoChannel channel) throws IOException {
        ByteBuffer asc;
        if (channel.dashFrameRate() > 0) {
            dash = new DashTrack(channel, true);
            mp4 = null;
            storage = null;
            asc = dash.config();
        } else {
            dash = null;
            Mp4Video.checkBoxes(channel);
            // The normal demuxer prepends ADTS. JAAD expects a raw access unit and separate ASC.
            var demuxer = MP4Demuxer.createRawMP4Demuxer(channel);
            mp4 = demuxer.getAudioTracks().stream().filter(MP4DemuxerTrack.class::isInstance)
                .map(MP4DemuxerTrack.class::cast)
                .filter(t -> t.getFrameCount() > 0 && "mp4a".equals(t.getFourcc())).findFirst()
                .orElseThrow(() -> new IOException("No MP4 AAC track"));
            asc = AACUtils.getCodecPrivate(mp4.getBox().getSampleEntries()[0]);
            storage = ByteBuffer.allocate(65536);
        }
        if (asc == null || asc.remaining() < 2 || asc.remaining() > 1024) throw new IOException("Invalid AAC configuration");
        config = NIOUtils.toArray(asc);
        if (((config[0] & 255) >>> 3) != 2) throw new IOException("Expected AAC-LC audio");
    }

    void seek(long ms) throws IOException {
        // Rebuild the overlapping filter bank and prime with a preceding sample on direct seeks.
        decoder = new AacLcDecoder(config);
        if (dash != null) dash.seek(ms);
        else if (!mp4.gotoFrame(Math.max(0L, Math.min(mp4.pts2Sample(ms, 1000) - 1L, mp4.getFrameCount() - 1))))
            throw new IOException("Cannot seek audio");
    }

    Pcm next() throws IOException {
        var packet = dash != null ? dash.next() : mp4.getNextFrame(storage.clear());
        if (packet == null) return null;
        decoder.decodeFrame(NIOUtils.toArray(packet.getData()), output);
        int channels = output.getChannels(), rate = output.getSampleRate();
        if (output.getBitsPerSample() != 16 || channels < 1 || channels > 2 || rate < 8000 || rate > 96000)
            throw new IOException("Unsupported AAC output format");
        var samples = ByteBuffer.wrap(output.getData())
            .order(output.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        short[] mono = new short[samples.remaining() / channels];
        for (int i = 0; i < mono.length; i++)
            mono[i] = channels == 1 ? samples.get() : (short) ((samples.get() + samples.get()) / 2);
        return new Pcm(Math.round(packet.getPtsD() * 1000), rate, mono);
    }
}
