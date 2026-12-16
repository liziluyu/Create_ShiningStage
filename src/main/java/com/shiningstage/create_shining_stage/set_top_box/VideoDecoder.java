package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;

import com.shiningstage.create_shining_stage.CreateShiningStage;
import com.shiningstage.create_shining_stage.monitor.MonitorResolution.AllocationSize;

/** One worker per source, with a single latest-frame mailbox for all its walls. */
final class VideoDecoder implements AutoCloseable {
    record Frame(int width, int height, byte[] rgb) {}
    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
    private final AtomicReference<Frame> latest = new AtomicReference<>();
    private final ArrayBlockingQueue<byte[]> spare = new ArrayBlockingQueue<>(2);
    final VideoState state;
    final AllocationSize size;
    private final Thread worker;
    private volatile boolean closed;
    volatile boolean failed;
    volatile long position;

    VideoDecoder(VideoState state, AllocationSize size, long position) {
        this.state = state;
        this.size = size;
        this.position = position;
        // COM initialization and every call through the transform must share one OS thread.
        worker = new Thread(this::decode, "Stage video decoder");
        worker.setDaemon(true);
        worker.start();
    }

    static long probe(String url) throws IOException, InterruptedException {
        return readSource(url, video -> withBackend(video, () -> 0L, decoder -> {
            if (decoder.read() == null) throw new IOException("Empty video");
            return false;
        }));
    }

    @FunctionalInterface
    private interface ReadVideo {
        void read(Mp4Video video) throws IOException, InterruptedException;
    }

    // The first fragment is only fetched by decoder.read(). An index alone doesn't establish playability.
    private static long readSource(String url, ReadVideo action) throws IOException, InterruptedException {
        try (var channel = new VideoChannel(url)) {
            while (true) {
                Mp4Video video = null;
                try {
                    video = Mp4Video.open(channel);
                    action.read(video);
                    return video.durationMs;
                } catch (IOException | RuntimeException | LinkageError failed) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    if (channel.dashFrameRate() > 0) {
                        try {
                            channel.switchToProgressive();
                            continue;
                        } catch (IOException | RuntimeException fallback) {
                            failed.addSuppressed(fallback);
                        }
                    }
                    if (!BilibiliPage.isSite(url)) throw failed;
                    BilibiliVideo.invalidate(url);
                    var problem = new BilibiliVideo.Failure(video == null ? "index" : "decode", "");
                    problem.initCause(failed);
                    throw problem;
                }
            }
        }
    }

    @FunctionalInterface
    private interface Playback {
        boolean run(AvcDecoder decoder) throws IOException, InterruptedException;
    }

    private static void withBackend(Mp4Video video, java.util.function.LongSupplier clock, Playback playback)
            throws IOException, InterruptedException {
        boolean windows = WINDOWS;
        while (!Thread.currentThread().isInterrupted()) {
            video.seek(clock.getAsLong());
            if (windows) {
                try (var decoder = new MediaFoundationDecoder(video)) {
                    if (!playback.run(decoder)) return;
                } catch (IOException | RuntimeException | LinkageError unavailable) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    windows = false;
                    CreateShiningStage.LOGGER.debug("Windows video decoding unavailable, using JCodec ({})",
                        unavailable.getClass().getSimpleName());
                }
            } else {
                try (var decoder = new JCodecDecoder(video)) {
                    if (!playback.run(decoder)) return;
                }
            }
        }
        throw new InterruptedException();
    }

    private void decode() {
        try {
            readSource(state.url(), video -> {
                if (!closed) withBackend(video, () -> Math.min(position, video.durationMs - 1), decoder -> play(video, decoder));
            });
        } catch (IOException | RuntimeException | LinkageError failure) {
            failed = !closed;
            if (failed) CreateShiningStage.LOGGER.debug("Stage video playback failed ({})", failure.getClass().getSimpleName());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Return true only when a newer key frame is available to catch up after a stall. */
    private boolean play(Mp4Video video, AvcDecoder decoder) throws IOException, InterruptedException {
        long start = position;
        long last = Long.MIN_VALUE;
        long lastUpdate = 0;
        YuvFrame picture = decoder.read();
        if (picture == null) throw new IOException("No decoded pictures");
        // A seek begins at an earlier IDR. Keep the last picture before the requested
        // position for paused videos and the very end of a single play.
        Frame still = null;
        try {
            while (!closed) {
                long pts = Math.max(0L, Math.min(picture.timeMs(), state.durationMs()));
                if (pts + 1500 < position && video.canSkipTo(position)) return true;
                boolean paused = !state.playing() || position >= state.durationMs();
                if (paused) {
                    if (pts <= position || still == null) {
                        recycle(still);
                        still = scale(picture);
                    }
                    if (pts >= position) break;
                } else if (pts >= start - 50 && (last == Long.MIN_VALUE || pts / 50 > last / 50)) {
                    while (!closed && pts > position + 20) Thread.sleep(10);
                    if (closed) return false;
                    long now = VideoState.localTime();
                    if (pts + 100 >= position || last == Long.MIN_VALUE || now - lastUpdate >= 125
                        || pts + 100 >= state.durationMs()) {
                        publish(scale(picture));
                        last = pts;
                        lastUpdate = now;
                    }
                }
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                picture = decoder.read();
                if (picture == null) break;
            }
            if (still != null && !closed) {
                publish(still);
                still = null;
            }
            return false;
        } finally {
            recycle(still);
        }
    }

    private Frame scale(YuvFrame source) {
        double ratio = Math.min((double) size.width() / source.width(), (double) size.height() / source.height());
        int width = Math.max(1, (int) Math.round(source.width() * ratio));
        int height = Math.max(1, (int) Math.round(source.height() * ratio));
        int bytes = width * height * 3;
        byte[] rgb = spare.poll();
        if (rgb == null || rgb.length != bytes) rgb = new byte[bytes];
        source.scaleRgb(rgb, width, height);
        return new Frame(width, height, rgb);
    }

    private void publish(Frame frame) { recycle(latest.getAndSet(frame)); }
    Frame poll() { return latest.getAndSet(null); }
    void recycle(Frame frame) { if (frame != null) spare.offer(frame.rgb); }

    @Override public void close() {
        closed = true;
        worker.interrupt();
    }
}
