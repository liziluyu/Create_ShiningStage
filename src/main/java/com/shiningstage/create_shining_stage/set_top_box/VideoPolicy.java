package com.shiningstage.create_shining_stage.set_top_box;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.shiningstage.create_shining_stage.Config;

import io.netty.handler.codec.DecoderException;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/** Server-selected rules for video sources and set-top box controls. */
public record VideoPolicy(int level, Set<String> whitelist) {
    private static final int MAX_WHITELIST = 256;
    private static final int MAX_HOST_LENGTH = 253;
    private static final String LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
    private static final Pattern HOST = Pattern.compile(LABEL + "(?:\\." + LABEL + ")*");

    public static VideoPolicy configured() {
        int level = Config.SET_TOP_BOX_RESTRICTION_LEVEL.get();
        if (level == 0 || level == 3) return new VideoPolicy(level, Set.of());
        LinkedHashSet<String> hosts = new LinkedHashSet<>();
        for (String entry : Config.SET_TOP_BOX_WHITELIST.get()) {
            if (hosts.size() == MAX_WHITELIST) break;
            String host = normalizeHost(entry);
            if (host != null) hosts.add(host);
        }
        return new VideoPolicy(level, Set.copyOf(hosts));
    }

    public boolean allows(String url) {
        String host = VideoState.host(url);
        if (host.isEmpty()) return false;
        // The Bilibili resolver always fetches the canonical page, even for a mobile or player URL.
        if (BilibiliPage.isSite(url)) {
            BilibiliPage page = BilibiliPage.parse(url);
            if (page == null) return false;
            if (level == 1) return true;
            host = VideoState.host(page.url());
        }
        return level == 0 || level == 3 || whitelist.contains(host);
    }

    public boolean canControl(ServerPlayer player) {
        if (player.isSpectator()) return false;
        return level != 3 || player.hasPermissions(2) || player.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(level);
        buf.writeVarInt(whitelist.size());
        for (String host : whitelist) buf.writeUtf(host, MAX_HOST_LENGTH);
    }

    public static VideoPolicy decode(FriendlyByteBuf buf) {
        int level = buf.readUnsignedByte();
        if (level > 3) throw new DecoderException("Invalid set-top box restriction level");
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_WHITELIST) throw new DecoderException("Set-top box whitelist exceeds limit");
        LinkedHashSet<String> hosts = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            String host = normalizeHost(buf.readUtf(MAX_HOST_LENGTH));
            if (host == null) throw new DecoderException("Invalid set-top box whitelist host");
            hosts.add(host);
        }
        return new VideoPolicy(level, Set.copyOf(hosts));
    }

    public static boolean isValidWhitelistHost(String value) {
        return normalizeHost(value) != null;
    }

    private static String normalizeHost(String value) {
        if (value == null) return null;
        String host = value.trim().toLowerCase(Locale.ROOT);
        if (host.isEmpty() || host.length() > MAX_HOST_LENGTH || !HOST.matcher(host).matches()) return null;
        return host;
    }
}
