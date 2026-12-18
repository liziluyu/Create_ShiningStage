package com.shiningstage.create_shining_stage;

import java.util.List;

import com.shiningstage.create_shining_stage.set_top_box.VideoPolicy;

import net.minecraft.resources.ResourceLocation;

import net.minecraftforge.common.ForgeConfigSpec;

public class Config {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    /**
     * Listening range in blocks, shared by every microphone: a sound is heard while its source stays
     * within this distance of the microphone, and its volume falls off linearly to silence at the edge.
     * 0 mutes every microphone. World-wide and read live, so it applies to microphones already placed
     * and to ones riding a contraption alike — which is the point of moving it off the value box: an
     * assembled structure has no block entity left to open a value box on.
     */
    public static final ForgeConfigSpec.IntValue MICROPHONE_RANGE = BUILDER
        .comment(
            "Listening range in blocks, shared by every microphone. A sound is heard while its source",
            "stays within this distance, and falls off linearly to silence at the edge. 0 mutes every",
            "microphone.")
        .defineInRange("microphoneRange", 16, 0, 64);

    public static final ForgeConfigSpec.IntValue FILL_LIGHT_RANGE = BUILDER
        .comment("Maximum fill light range in blocks.")
        .defineInRange("fillLightRange", 32, 1, 32);

    public static final ForgeConfigSpec.BooleanValue ALLOW_CAMERA_CHUNK_REQUESTS = BUILDER
        .comment(
            "Allow camera feeds to request chunks that are already loaded on the server. Requests are",
            "counted once per player per chunk against a shared server-wide per-tick budget, including",
            "requests that do not find a loaded chunk. Disabled by default. Camera pose synchronization",
            "continues to work while this option is disabled.")
        .define("allowCameraChunkRequests", false);

    public static final ForgeConfigSpec.IntValue CAMERA_CHUNK_BUDGET_PER_TICK = BUILDER
        .comment(
            "Maximum camera chunk requests per server tick across all players. Only already-loaded",
            "chunks are queried. Each player-chunk request counts toward the shared budget, including",
            "requests that do not find a loaded chunk.")
        .defineInRange("cameraChunkBudgetPerTick", 8, 1, 256);

    public static final ForgeConfigSpec.IntValue SET_TOP_BOX_RESTRICTION_LEVEL = BUILDER
        .comment("Set-top box playback restrictions. Viewers connect directly to the source, which can see their IP.",
            "0 permits any supported video and warns players on their first login at this level.",
            "1 permits Bilibili video pages and whitelisted hosts. 2 permits only whitelisted hosts.",
            "3 permits any supported video but only operators (permission level 2+) or the host can control playback.")
        .defineInRange("setTopBoxRestrictionLevel", 1, 0, 3);

    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> SET_TOP_BOX_WHITELIST = BUILDER
        .comment("Allowed exact HTTPS host names, e.g. media.example.com. Only the first 256 unique names are used.",
            "Do not include schemes, paths, ports, or wildcards. Bilibili pages use www.bilibili.com.")
        .defineListAllowEmpty("setTopBoxWhitelist", List.of(), value -> value instanceof String host
            && VideoPolicy.isValidWhitelistHost(host));

    /**
     * Speakers this close together that heard the same sound are replayed as one source at their common
     * centre, with their volumes summed; see SoundRelayHandler#flush. Speakers further apart stay
     * separate sources, which is what keeps a wide array worth building. 0 replays at every speaker
     * separately, the behaviour before grouping existed.
     */
    public static final ForgeConfigSpec.DoubleValue SPEAKER_CLUSTER_RADIUS = BUILDER
        .comment(
            "Distance in blocks within which speakers that heard the same sound are replayed as one",
            "source at their common centre, with their volumes summed. 0 replays at every speaker",
            "separately; larger values collapse a wider array into a single source.")
        .defineInRange("speakerClusterRadius", 2.0, 0.0, 64.0);

    /** Additional item registry ids accepted by position_zero, regardless of namespace or weapon tag. */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> POSITION_ZERO_ADDITIONAL_ITEMS = BUILDER
        .comment("Additional item registry ids accepted by position_zero, for example examplemod:greatsword.")
        .defineListAllowEmpty("positionZeroAdditionalItems", List.of(),
            value -> value instanceof String id && ResourceLocation.tryParse(id) != null);

    public static final ForgeConfigSpec SPEC = BUILDER.build();
}
