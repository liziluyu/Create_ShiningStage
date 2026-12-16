package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import javax.sound.sampled.AudioFormat;

import com.shiningstage.create_shining_stage.CreateShiningStage;

import net.minecraft.client.sounds.AudioStream;

/** One decoder, PCM ring and spatial voice per source. The sound thread never waits for I/O. */
final class AudioFeed implements AutoCloseable {
    private static final int LOOKAHEAD_MS = 2000;
    private static final int PREBUFFER_MS = 700;
    private static final int BLOCK_MS = 100;
    private final Thread worker;
    private final String url;
    private volatile boolean closed;
    volatile boolean failed;
    volatile boolean ready;
    private volatile long origin;
    private short[] ring;
    private int rate;
    private long start, end;

    AudioFeed(String url, long position) {
        this.url = url;
        sync(position);
        worker = new Thread(this::decode, "Stage speaker audio");
        worker.setDaemon(true);
        worker.start();
    }

    void sync(long position) { origin = VideoState.localTime() - position; }
    private long position() { return Math.max(0, VideoState.localTime() - origin); }
    private long sampleAt(long ms) { return ms * rate / 1000; }

    private void decode() {
        try (var channel = new VideoChannel(url, true)) {
            var track = new AacTrack(channel);
            track.seek(position());
            boolean any = false;
            long sampledAt = position();
            while (!closed) {
                var pcm = track.next();
                if (pcm == null) {
                    if (!any) throw new IOException("Empty audio track");
                    ready = true;
                    return;
                }
                long current = position();
                if (pcm.timeMs() + 2500 < current && current - sampledAt > 2500) {
                    track.seek(current);
                    sampledAt = current;
                    continue;
                }
                // DASH seeks can land well before the target. Skip old compressed packets
                // via a seek only after a stall, not every time the first segment is long.
                sampledAt = current;
                if (pcm.timeMs() + 150 < current) continue;
                while (!closed && pcm.timeMs() > position() + LOOKAHEAD_MS) Thread.sleep(15);
                if (closed) return;
                append(pcm);
                any = true;
                if (end >= sampleAt(position() + PREBUFFER_MS)) ready = true;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException | LinkageError failure) {
            if (!closed) {
                failed = true;
                CreateShiningStage.LOGGER.debug("Stage speaker audio unavailable ({})", failure.getClass().getSimpleName());
            }
        }
    }

    private synchronized void append(AacTrack.Pcm pcm) throws IOException {
        if (ring == null) {
            rate = pcm.rate();
            ring = new short[rate * 4];
            start = end = Math.max(0, sampleAt(pcm.timeMs()));
        }
        if (pcm.rate() != rate || pcm.samples().length > ring.length) throw new IOException("Unexpected AAC format change");
        long pts = sampleAt(pcm.timeMs());
        // Small PTS jitter at fragment boundaries must not erase the queued audio.
        // A real gap advances the timeline with silence, retaining the samples before it.
        long gap = pts - end;
        if (Math.abs(gap) >= ring.length) start = end = Math.max(0, pts);
        else if (gap > rate / 100) {
            while (end < pts) ring[(int) (end++ % ring.length)] = 0;
        }
        short[] samples = pcm.samples();
        int skip = gap < -rate / 100 && gap > -ring.length ? (int) Math.min(-gap, samples.length) : 0;
        int length = samples.length - skip;
        int at = (int) (end % ring.length);
        int first = Math.min(length, ring.length - at);
        System.arraycopy(samples, skip, ring, at, first);
        System.arraycopy(samples, skip + first, ring, 0, length - first);
        end += length;
        start = Math.max(start, end - ring.length);
    }

    AudioStream stream() {
        return new AudioStream() {
            private final AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
            // Vanilla enqueues four buffers. Read the first one at the current timeline
            // position, then consume continuous samples independently of tick jitter.
            private final ByteBuffer block = ByteBuffer.allocateDirect((int) sampleAt(BLOCK_MS) * 2)
                .order(ByteOrder.nativeOrder());
            private long cursor = -1;
            private final int fade = Math.max(1, rate / 250);
            private int attack;
            private volatile boolean stopped;

            @Override public AudioFormat getFormat() { return format; }

            @Override public ByteBuffer read(int size) {
                if (closed || stopped) return null;
                long now = sampleAt(position());
                if (cursor < now - rate / 10 || cursor > now + sampleAt(BLOCK_MS * 6) || cursor < 0) {
                    cursor = now;
                    attack = 0;
                }
                block.clear().limit(Math.min(block.capacity(), size & ~1));
                synchronized (AudioFeed.this) {
                    while (block.hasRemaining()) {
                        if (cursor < start || cursor >= end) {
                            block.putShort((short) 0);
                            attack = 0;
                        } else {
                            // Soften the transition only at start or actual underruns.
                            if (attack < fade) attack++;
                            int gain = (int) Math.min(attack, end - cursor);
                            short value = ring[(int) (cursor % ring.length)];
                            block.putShort(gain == fade ? value : (short) (value * gain / fade));
                        }
                        cursor++;
                    }
                }
                // Silence on underrun keeps the stream alive and follows the server clock.
                return block.flip();
            }

            @Override public void close() { stopped = true; }
        };
    }

    @Override public void close() {
        closed = true;
        worker.interrupt();
    }
}
