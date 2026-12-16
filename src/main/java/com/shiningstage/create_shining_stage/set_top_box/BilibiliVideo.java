package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;

/** Public video pages only. Signed CDN addresses stay local to the consenting client. */
final class BilibiliVideo {
    private static final Pattern STATE = Pattern.compile("window\\.__INITIAL_STATE__\\s*=\\s*(?=\\{)");
    private static final Pattern PLAY_INFO = Pattern.compile("window\\.__playinfo__\\s*=\\s*(?=\\{)");
    private static final String SITE = "https://www.bilibili.com/";
    private static final String NAV = "web-interface/nav";
    private static final int[] WBI_ORDER = {
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13
    };
    private static final int MAX_JSON = 2 * 1024 * 1024;
    // Reuse a resolution across first-frame probing, control changes and short loops.
    private static final Cache<String, Stream> CACHE = CacheBuilder.newBuilder()
        .maximumSize(16).expireAfterWrite(5, TimeUnit.MINUTES).build();

    record Stream(List<URI> urls, double fps, long aid, long cid, List<URI> audio) {
        Stream audioOnly() throws IOException {
            if (fps == 0) return this; // Progressive MP4 carries both tracks.
            if (audio.isEmpty()) throw new IOException("No AAC audio representation");
            return new Stream(audio, fps, aid, cid, List.of());
        }
    }

    static final class Failure extends IOException {
        final String reason, detail;

        Failure(String reason, String detail) {
            super(reason + " " + detail);
            this.reason = reason;
            this.detail = detail;
        }
    }

    static void disconnect() { CACHE.invalidateAll(); }
    static void invalidate(String url) { CACHE.invalidate(url); }

    static Stream resolve(String url, CloseableHttpClient http) throws IOException {
        Stream cached = CACHE.getIfPresent(url);
        if (cached != null) return cached;
        BilibiliPage page = BilibiliPage.parse(url);
        if (page == null) throw new Failure("invalid", "");
        String id = page.id();
        var embedded = readPage(page, http);
        JsonObject info = embedded.info;
        if (info == null) {
            String query = id.startsWith("BV") ? "bvid=" + id : "aid=" + id.substring(2);
            info = request(http, "web-interface/view?" + query);
        }
        if (!text(info, "redirect_url").isEmpty() || flagged(info.getAsJsonObject("rights"), "pay")
                || flagged(info.getAsJsonObject("rights"), "ugc_pay"))
            throw new Failure("restricted", "");
        long aid = info.get("aid").getAsLong();
        long cid = partId(info, page.part());
        if (cid <= 0 || aid <= 0) throw new Failure("part", "");
        // A page may carry the first part's player data even with ?p= in the address.
        Stream result = null;
        if (embedded.player != null && (embedded.cid == cid || (embedded.cid == 0 && page.part() == 1)))
            result = select(embedded.player, aid, cid, true);
        if (result == null) {
            String key = guestKey(http);
            result = select(playInfo(http, key, aid, cid, 16), aid, cid, true);
            if (result == null) return progressive(url, http, key, aid, cid);
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        CACHE.put(url, result);
        return result;
    }

    private record Embedded(JsonObject info, JsonObject player, long cid) {}
    private static final Embedded EMPTY = new Embedded(null, null, 0);

    private static long partId(JsonObject info, int part) throws Failure {
        if (info.has("pages") && info.get("pages").isJsonArray()) {
            int ordinal = 0;
            for (var entry : info.getAsJsonArray("pages")) {
                var item = entry.getAsJsonObject();
                ordinal++;
                if ((item.has("page") ? item.get("page").getAsInt() : ordinal) == part)
                    return item.get("cid").getAsLong();
            }
        }
        if (part == 1 && info.has("cid")) return info.get("cid").getAsLong();
        throw new Failure("part", "");
    }

    // Read the public data already supplied to the web player. Never execute page scripts.
    private static Embedded readPage(BilibiliPage page, CloseableHttpClient http) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpGet request = new HttpGet(page.url());
        headers(request);
        request.setHeader("Accept", "text/html");
        try (var response = http.execute(request)) {
            if (response.getStatusLine().getStatusCode() != 200 || response.getEntity() == null) return EMPTY;
            byte[] bytes = response.getEntity().getContent().readNBytes(MAX_JSON);
            String html = new String(bytes, StandardCharsets.UTF_8);
            JsonObject state = assignedObject(html, STATE);
            if (state == null || !state.has("videoData")) return EMPTY;
            JsonObject info = state.getAsJsonObject("videoData");
            String id = page.id().startsWith("BV") ? text(info, "bvid") : "av" + text(info, "aid");
            if (!page.id().equals(id) || !info.has("aid") || !info.has("pages")) return EMPTY;
            long cid = state.has("cid") ? state.get("cid").getAsLong() : 0;
            JsonObject play = assignedObject(html, PLAY_INFO);
            JsonObject data = play != null && "0".equals(text(play, "code")) ? play.getAsJsonObject("data") : null;
            if (data != null && data.has("cid")) cid = data.get("cid").getAsLong();
            return new Embedded(info, data, cid);
        } catch (IOException | RuntimeException unavailable) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            return EMPTY;
        }
    }

    private static JsonObject assignedObject(String html, Pattern assignment) {
        var match = assignment.matcher(html);
        if (!match.find()) return null;
        try (var reader = new JsonReader(new StringReader(html.substring(match.end())))) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    static Stream progressive(String url, CloseableHttpClient http, Stream dash) throws IOException {
        return progressive(url, http, guestKey(http), dash.aid, dash.cid);
    }

    private static Stream progressive(String url, CloseableHttpClient http, String key, long aid, long cid)
            throws IOException {
        Stream result = select(playInfo(http, key, aid, cid, 1), aid, cid, false);
        if (result == null) throw new Failure("format", "");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        CACHE.put(url, result);
        return result;
    }

    private static String guestKey(CloseableHttpClient http) throws IOException {
        JsonObject images = request(http, NAV).getAsJsonObject("wbi_img");
        StringBuilder raw = new StringBuilder(64);
        for (String field : List.of("img_url", "sub_url")) {
            String value = text(images, field);
            int start = value.lastIndexOf('/') + 1, end = value.lastIndexOf('.');
            if (end - start != 32) throw new IOException("Invalid Bilibili player metadata");
            raw.append(value, start, end);
        }
        StringBuilder key = new StringBuilder(32);
        for (int i : WBI_ORDER) key.append(raw.charAt(i));
        return key.toString();
    }

    // WBI signs the sorted player parameters with the public guest key.
    private static JsonObject playInfo(CloseableHttpClient http, String key, long aid, long cid, int format)
            throws IOException {
        String query = "avid=" + aid + "&cid=" + cid + "&fnval=" + format
            + "&fnver=0" + (format == 1 ? "&platform=html5" : "") + "&qn=32&wts=" + System.currentTimeMillis() / 1000;
        try {
            byte[] signature = MessageDigest.getInstance("MD5").digest((query + key).getBytes(StandardCharsets.UTF_8));
            return request(http, "player/wbi/playurl?" + query + "&w_rid=" + HexFormat.of().formatHex(signature));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("WBI request signing unavailable", unavailable);
        }
    }

    static void headers(HttpGet request) {
        request.setHeader("Referer", SITE);
        request.setHeader("User-Agent", "CreateShiningStage/1.0 (Minecraft video player)");
    }

    private static JsonObject request(CloseableHttpClient http, String path) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpGet request = new HttpGet("https://api.bilibili.com/x/" + path);
        headers(request);
        request.setHeader("Accept", "application/json");
        try (var response = http.execute(request)) {
            var entity = response.getEntity();
            if (response.getStatusLine().getStatusCode() != 200 || entity == null || entity.getContentLength() > MAX_JSON)
                throw new Failure("api", "HTTP " + response.getStatusLine().getStatusCode());
            byte[] json = entity.getContent().readNBytes(MAX_JSON + 1);
            if (json.length > MAX_JSON) throw new IOException("Oversized Bilibili response");
            JsonObject root = JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
            String code = text(root, "code");
            boolean guestNav = NAV.equals(path) && "-101".equals(code);
            if ((!guestNav && !"0".equals(code)) || !root.has("data") || !root.get("data").isJsonObject())
                throw new Failure("api", code.matches("-?[0-9]{1,10}") ? code : "?");
            return root.getAsJsonObject("data");
        }
    }

    private static Stream select(JsonObject data, long aid, long cid, boolean allowDash) throws IOException {
        if (flagged(data, "is_preview") || flagged(data, "isPreview") || flagged(data, "is_drm")
                || !text(data, "v_voucher").isEmpty())
            throw new Failure("restricted", "");
        Stream best = null;
        int quality = 0;
        if (allowDash && data.has("dash") && data.get("dash").isJsonObject()) {
            var dash = data.getAsJsonObject("dash");
            var tracks = dash.getAsJsonArray("video");
            List<URI> audio = audioUrls(dash);
            if (tracks != null) for (var entry : tracks) {
                if (!entry.isJsonObject()) continue;
                var track = entry.getAsJsonObject();
                int qn = switch (text(track, "id")) { case "32" -> 32; case "16" -> 16; default -> 0; };
                String codec = text(track, "codecid");
                boolean avc = codec.isEmpty() ? text(track, "codecs").startsWith("avc1") : codec.equals("7");
                if (qn <= quality || !avc) continue;
                List<URI> urls = sources(track, "baseUrl", "base_url");
                if (urls.isEmpty()) continue;
                best = new Stream(urls, frameRate(text(track, "frameRate", "frame_rate")), aid, cid, audio);
                quality = qn;
            }
        }
        if (best != null) return best;
        if (data.has("durl") && data.get("durl").isJsonArray() && data.getAsJsonArray("durl").size() == 1
                && (text(data, "format").startsWith("mp4") || "mp4".equals(text(data, "type")))) {
            var urls = sources(data.getAsJsonArray("durl").get(0).getAsJsonObject(), "url");
            if (!urls.isEmpty()) return new Stream(urls, 0, aid, cid, List.of());
        }
        return null;
    }

    // Prefer the smallest AAC-LC representation; positional playback is mono.
    private static List<URI> audioUrls(JsonObject dash) {
        List<URI> selected = List.of();
        long rate = Long.MAX_VALUE;
        if (!dash.has("audio") || !dash.get("audio").isJsonArray()) return selected;
        for (var entry : dash.getAsJsonArray("audio")) {
            if (!entry.isJsonObject()) continue;
            var track = entry.getAsJsonObject();
            if (!"mp4a.40.2".equalsIgnoreCase(text(track, "codecs"))) continue;
            String bits = text(track, "bandwidth");
            long candidate = bits.matches("[0-9]{1,10}") ? Long.parseLong(bits) : Integer.MAX_VALUE;
            if (candidate >= rate) continue;
            var urls = sources(track, "baseUrl", "base_url");
            if (urls.isEmpty()) continue;
            selected = urls;
            rate = candidate;
        }
        return selected;
    }

    private static double frameRate(String value) {
        try {
            String[] parts = value.split("/", 2);
            double fps = Double.parseDouble(parts[0]) / (parts.length > 1 ? Double.parseDouble(parts[1]) : 1);
            if (fps > 0 && fps <= 120) return fps;
        } catch (NumberFormatException ignored) {}
        return 30;
    }

    private static List<URI> sources(JsonObject track, String... primary) {
        var urls = new ArrayList<URI>();
        addSource(urls, text(track, primary));
        for (String key : List.of("backupUrl", "backup_url")) {
            if (!track.has(key) || !track.get(key).isJsonArray()) continue;
            for (var backup : track.getAsJsonArray(key)) {
                if (urls.size() >= 3) break;
                if (backup.isJsonPrimitive()) addSource(urls, backup.getAsString());
            }
        }
        return List.copyOf(urls);
    }

    private static void addSource(List<URI> urls, String value) {
        if (value.length() > 8192) return;
        try {
            if (value.startsWith("//")) value = "https:" + value;
            if (value.startsWith("http://")) value = "https://" + value.substring(7);
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getFragment() != null || (uri.getPort() != -1 && uri.getPort() != 443)) return;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if ((host.endsWith(".bilivideo.com") || host.endsWith(".bilivideo.cn")) && !urls.contains(uri))
                urls.add(uri);
        } catch (IllegalArgumentException ignored) {}
    }

    private static boolean flagged(JsonObject obj, String name) {
        String flag = text(obj, name);
        return "1".equals(flag) || "true".equals(flag);
    }

    private static String text(JsonObject obj, String... keys) {
        if (obj != null) for (String key : keys) {
            var value = obj.get(key);
            if (value != null && value.isJsonPrimitive()) return value.getAsString();
        }
        return "";
    }
}
