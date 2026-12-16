package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.NonWritableChannelException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.jcodec.common.io.SeekableByteChannel;

/** Read-only, seekable HTTPS input. Neither decoder is given an address to resolve or open. */
final class VideoChannel implements SeekableByteChannel {
    private static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)");
    private static final int PAGE = 512 * 1024;
    private static final int MAX_WHOLE_FILE = 32 * 1024 * 1024;
    // Progressive audio and video have independent cursors in one interleaved file.
    // Share immutable response bytes while the file is open, never an HTTP client or cursor.
    private static final Map<URI, SharedFile> FILES = new HashMap<>();
    private record Range(long start, byte[] bytes) {}
    private static final class SharedFile {
        final ArrayDeque<Range> pages = new ArrayDeque<>();
        int readers;
        byte[] header;
        long length;
        String tag;
    }
    private SharedFile shared;
    private URI fileKey;
    private final String url;
    private BilibiliVideo.Stream stream;
    private URI uri;
    private int source;
    private final CloseableHttpClient http;
    private long position, length = -1, start;
    private byte[] data = new byte[0];
    private byte[] header = data;
    private boolean open = true;
    private String tag;

    VideoChannel(String url) throws IOException {
        this(url, false);
    }

    VideoChannel(String url, boolean audio) throws IOException {
        if (VideoState.host(url).isEmpty()) throw new IOException("Invalid HTTPS media URL");
        this.url = url;
        http = HttpClients.custom().disableAutomaticRetries().disableRedirectHandling()
            .disableCookieManagement().setDnsResolver(VideoChannel::resolve)
            .setDefaultRequestConfig(RequestConfig.custom().setConnectTimeout(6000)
                .setConnectionRequestTimeout(6000).setSocketTimeout(12000).build()).build();
        try {
            stream = BilibiliPage.isSite(url) ? BilibiliVideo.resolve(url, http) : null;
            if (audio && stream != null) stream = stream.audioOnly();
            uri = stream == null ? URI.create(url) : stream.urls().getFirst();
            if (dashFrameRate() == 0) shareFile();
        } catch (IOException | RuntimeException failure) {
            http.close();
            throw failure;
        }
    }

    double dashFrameRate() { return stream == null ? 0 : stream.fps(); }

    private void shareFile() {
        synchronized (FILES) {
            fileKey = uri;
            shared = FILES.computeIfAbsent(fileKey, key -> new SharedFile());
            shared.readers++;
        }
    }

    void switchToProgressive() throws IOException {
        stream = BilibiliVideo.progressive(url, http, stream);
        source = 0;
        uri = stream.urls().getFirst();
        shareFile();
        length = -1;
        position = start = 0;
        header = data = new byte[0];
        tag = null;
    }

    // Pin the connection to the addresses checked here, including after a seek/reconnect.
    private static InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] all = InetAddress.getAllByName(host);
        for (InetAddress address : all) {
            byte[] bytes = address.getAddress();
            int a = bytes[0] & 255, b = bytes[1] & 255;
            boolean special = bytes.length == 4
                ? a == 0 || a >= 224 || (a == 100 && b >= 64 && b <= 127)
                    || (a == 198 && (b == 18 || b == 19)) || (a == 192 && b == 0)
                : (a & 0xe0) != 0x20 || (a == 0x20 && (b == 2 || (b == 1 && bytes[2] == 0)));
            if (special || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress())
                throw new UnknownHostException("Non-public video address");
        }
        return all;
    }

    private void fetch(long offset) throws IOException {
        if (shared == null) {
            loadRange(offset);
            return;
        }
        synchronized (shared) {
            if (shared.header != null) {
                length = shared.length;
                if (offset == 0) {
                    start = 0;
                    data = header = shared.header;
                    tag = shared.tag;
                    return;
                }
                for (var page : shared.pages) {
                    if (offset >= page.start && offset - page.start < page.bytes.length) {
                        start = page.start;
                        data = page.bytes;
                        return;
                    }
                }
            }
            loadRange(offset);
            if (offset == 0) {
                shared.header = header;
                shared.length = length;
                shared.tag = tag;
            } else {
                if (shared.pages.size() == 6) shared.pages.removeFirst();
                shared.pages.addLast(new Range(start, data));
            }
        }
    }

    private void loadRange(long offset) throws IOException {
        while (true) {
            try {
                fetchRange(offset);
                return;
            } catch (IOException failure) {
                if (stream == null || Thread.currentThread().isInterrupted()) throw failure;
                if (++source >= stream.urls().size()) {
                    BilibiliVideo.invalidate(url);
                    throw failure;
                }
                uri = stream.urls().get(source);
                tag = null; // A mirror may use a different ETag for the same representation.
            }
        }
    }

    private void fetchRange(long offset) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpGet request = new HttpGet(uri);
        // Allow compressed HTML and JSON, but media byte offsets always refer to the identity encoding.
        request.setHeader("Accept-Encoding", "identity");
        if (stream != null) BilibiliVideo.headers(request);
        long end = length < 0 ? 65535 : Math.min(length - 1, offset + PAGE - 1);
        request.setHeader("Range", "bytes=" + offset + "-" + end);
        if (tag != null) request.setHeader("If-Match", tag);
        try (var response = http.execute(request)) {
            int code = response.getStatusLine().getStatusCode();
            if (stream != null && code != 206 && code != 200)
                throw new BilibiliVideo.Failure("cdn", "HTTP " + code);
            var body = response.getEntity();
            if (body == null) throw new IOException("Missing video body");
            int count;
            if (code == 206) {
                var header = response.getFirstHeader("Content-Range");
                var range = RANGE.matcher(header == null ? "" : header.getValue());
                if (!range.matches() || Long.parseLong(range.group(1)) != offset)
                    throw new IOException("Unexpected video range");
                long last = Long.parseLong(range.group(2)), total = Long.parseLong(range.group(3));
                if (last < offset || last > end || total <= last || (length >= 0 && total != length))
                    throw new IOException("Inconsistent video length");
                length = total;
                count = (int) (last - offset + 1);
            } else if (code == 200 && length < 0 && body.getContentLength() > 0
                    && body.getContentLength() <= MAX_WHOLE_FILE) {
                length = count = (int) body.getContentLength();
            } else throw new IOException("Unsupported video response or missing byte ranges");
            var etag = response.getFirstHeader("ETag");
            if (etag != null && etag.getValue().startsWith("\"")) tag = etag.getValue();
            byte[] next = body.getContent().readNBytes(count);
            if (next.length != count) throw new IOException("Incomplete video range");
            start = offset;
            data = next;
            if (offset == 0) header = next;
        }
    }

    @Override public int read(ByteBuffer dst) throws IOException {
        if (!open) throw new IOException("Closed video channel");
        if (!dst.hasRemaining()) return 0;
        if (position >= size()) return -1;
        int initial = dst.position();
        while (dst.hasRemaining() && position < length) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            // Keep the header when the parser seeks to an index after mdat.
            boolean atHead = position < header.length;
            if (!atHead && (position < start || position >= start + data.length)) fetch(position);
            byte[] page = atHead ? header : data;
            int offset = (int) (atHead ? position : position - start);
            int n = Math.min(dst.remaining(), page.length - offset);
            dst.put(page, offset, n);
            position += n;
        }
        return dst.position() - initial;
    }

    @Override public long size() throws IOException {
        if (length < 0) fetch(0);
        return length;
    }

    @Override public VideoChannel setPosition(long offset) throws IOException {
        if (offset < 0) throw new IOException("Negative video offset");
        position = offset;
        return this;
    }

    @Override public long position() { return position; }
    @Override public boolean isOpen() { return open; }
    @Override public int write(ByteBuffer src) { throw new NonWritableChannelException(); }
    @Override public VideoChannel truncate(long size) { throw new NonWritableChannelException(); }
    @Override public void close() throws IOException {
        if (!open) return;
        open = false;
        if (shared != null) synchronized (FILES) {
            if (--shared.readers == 0) FILES.remove(fileKey, shared);
        }
        http.close();
    }
}
