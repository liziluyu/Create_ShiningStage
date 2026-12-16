package com.shiningstage.create_shining_stage.set_top_box;

import java.util.regex.Pattern;

/** Reconstruct the public page from the video ID and part only. Never send pasted tracking parameters. */
record BilibiliPage(String id, int part) {
    private static final String ID = "(?i:BV)[a-zA-Z0-9]{10}|(?i:av)[1-9][0-9]{0,18}";
    private static final Pattern SITE = Pattern.compile(
        "(?i)^(?:(?:https?:)?//)?(?:(?:www|m|player)\\.)?bilibili\\.com(?::443)?(?=/|$)");
    private static final Pattern VIDEO = Pattern.compile("(?i)^/video/(" + ID + ")/?$");
    private static final Pattern IDENTIFIER = Pattern.compile(ID);

    static boolean isSite(String input) {
        return SITE.matcher(input).find();
    }

    static BilibiliPage parse(String input) {
        var site = SITE.matcher(input);
        if (!site.find()) return null;
        int hash = input.indexOf('#', site.end());
        int end = hash < 0 ? input.length() : hash;
        while (end > site.end() && "，。；、！？）》】」”’>,;.!".indexOf(input.charAt(end - 1)) >= 0) end--;
        String rest = input.substring(site.end(), end);
        int question = rest.indexOf('?');
        String path = question < 0 ? rest : rest.substring(0, question);
        var video = VIDEO.matcher(path);
        String id = video.matches() ? video.group(1) : null;
        boolean player = path.equals("/player.html");
        boolean list = path.startsWith("/list/") || path.startsWith("/medialist/play/");
        if (id == null && !player && !list) return null;
        int part = 1;
        if (question >= 0) {
            for (String pair : rest.substring(question + 1).split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                String key = pair.substring(0, eq), value = pair.substring(eq + 1);
                if (key.equals("p") || (player && key.equals("page"))) {
                    if (!value.matches("[0-9]{1,6}")) return null;
                    part = Integer.parseInt(value);
                    if (part == 0) return null;
                } else if (player || list) {
                    if (key.equals("bvid") && IDENTIFIER.matcher(value).matches()) id = value;
                    if (key.equals("aid") && id == null && value.matches("[1-9][0-9]{0,18}")) id = "av" + value;
                }
            }
        }
        if (id == null) return null;
        String prefix = id.regionMatches(true, 0, "BV", 0, 2) ? "BV" : "av";
        return new BilibiliPage(prefix + id.substring(2), part);
    }

    String url() {
        return "https://www.bilibili.com/video/" + id + "/" + (part == 1 ? "" : "?p=" + part);
    }
}
