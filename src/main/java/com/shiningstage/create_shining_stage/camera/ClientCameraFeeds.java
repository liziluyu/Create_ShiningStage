package com.shiningstage.create_shining_stage.camera;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;

import com.shiningstage.create_shining_stage.monitor.MonitorBindingOutliner;
import com.shiningstage.create_shining_stage.monitor.MonitorBlockEntity;
import com.shiningstage.create_shining_stage.monitor.MonitorRenderTypes;
import com.shiningstage.create_shining_stage.monitor.MonitorWall;

import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;

import net.minecraftforge.event.TickEvent;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

/** Client-owned camera images. Servers only store monitor bindings, never images or render targets. */
public final class ClientCameraFeeds {
    public static final int PIXELS_PER_BLOCK = 64;
    public static final int FRAMES_PER_SECOND = 20;
    // Two color/depth targets per feed: 8M pixels reserve about 128 MiB in total.
    private static final long MAX_TARGET_PIXELS = 8L * 1024 * 1024;
    private static final int MAX_FEEDS = 8;
    private static final long FRAME_INTERVAL_NS = 1_000_000_000L / FRAMES_PER_SECOND;
    private static final Logger LOGGER = LogUtils.getLogger();

    // Only the main view adds requests. Looking at a screen inside a camera image cannot start a
    // second camera, and a screen never calls renderLevel while the world's buffers are in flight.
    private static final Set<FeedKey> REQUESTED = new LinkedHashSet<>();
    // Remember allocation failures independently of the released targets until the screen leaves view.
    private static final Set<FeedKey> FAILED = new LinkedHashSet<>();
    private static final Map<FeedKey, Feed> FEEDS = new LinkedHashMap<>();
    private static final Map<CameraSourceKey, ClientCameraSources.CameraPose> SOURCE_POSES = new HashMap<>();
    private static final Set<CameraSourceKey> LOCAL_SOURCES = new LinkedHashSet<>();
    private static float partialTick;
    @Nullable private static ClientLevel level;
    private static boolean renderingCamera;
    private static boolean suspended;
    @Nullable private static Marker observer;
    // One 16x16 map for all feeds. Like the main lightmap, its dynamic texture is registered
    // with the client's TextureManager and lives across level changes and resource reloads.
    @Nullable private static LightTexture cameraLight;
    private static long lightTick = Long.MIN_VALUE;

    private ClientCameraFeeds() {
    }

    public static boolean isRenderingCamera() {
        return renderingCamera;
    }

    @Nullable
    public static LightTexture activeCameraLight() {
        return renderingCamera && RenderSystem.isOnRenderThread() ? cameraLight : null;
    }

    private static void prepareCameraView(Minecraft minecraft, ClientCameraSources.CameraPose pose) {
        // A detached marker keeps the lens independent of player position and vision effects.
        if (observer == null) observer = new Marker(EntityType.MARKER, level);
        observer.moveTo(pose.position().x, pose.position().y, pose.position().z, 0, 0);

        if (cameraLight == null) cameraLight = new LightTexture(minecraft.gameRenderer, minecraft);
        long tick = level.getGameTime();
        if (lightTick != tick) {
            cameraLight.tick();
            cameraLight.updateLightTexture(partialTick);
            lightTick = tick;
        }
    }

    /** Called only after the monitor renderer has established that its front faces this view. */
    @Nullable
    public static RenderType getRenderType(MonitorBlockEntity monitor, MonitorWall.Wall wall,
                                           double monitorDistanceSquared) {
        Minecraft minecraft = Minecraft.getInstance();
        if (suspended || !wall.fullyLoaded()) return null;
        GlobalPos source = wall.camera(monitor.getLevel());
        if (level == null || level != minecraft.level
            || (monitor.getLevel() != level && !(monitor.getLevel() instanceof VirtualRenderWorld)) || source == null
            || !source.dimension().equals(level.dimension())) {
            return null;
        }
        var cameraId = wall.cameraId(monitor.getLevel());
        CameraSourceKey sourceKey = new CameraSourceKey(source.pos().immutable(), cameraId);
        FeedKey key = new FeedKey(sourceKey, pixelSize(wall.width(), wall.height()),
            pixelSize(wall.height(), wall.width()));
        boolean mainView = !isRenderingCamera();
        if (FAILED.contains(key)) {
            // Track visibility even after the remote pose expires, without renewing its lease.
            if (mainView) REQUESTED.add(key);
            return null;
        }
        ClientCameraSources.CameraPose cameraPose = resolveSource(sourceKey);
        if (mainView)
            ClientCameraViewing.request(monitor.getMonitorId(), sourceKey, monitorDistanceSquared,
                cameraPose, LOCAL_SOURCES.contains(sourceKey));
        if (cameraPose == null || cameraPose.range() == 0) return null;
        if (mainView) REQUESTED.add(key);
        Feed feed = FEEDS.get(key);
        return feed != null && feed.ready ? feed.screenType : null;
    }

    /** A stopped, known camera renders black; missing or unbound cameras retain the unavailable tint. */
    public static boolean isStopped(MonitorBlockEntity monitor, MonitorWall.Wall wall) {
        GlobalPos source = wall.camera(monitor.getLevel());
        if (source == null || level == null || !source.dimension().equals(level.dimension())) return false;
        ClientCameraSources.CameraPose pose = resolveSource(new CameraSourceKey(source.pos().immutable(),
            wall.cameraId(monitor.getLevel())));
        return pose != null && pose.range() == 0;
    }

    @Nullable
    private static ClientCameraSources.CameraPose resolveSource(CameraSourceKey source) {
        if (!SOURCE_POSES.containsKey(source)) {
            ClientCameraSources.CameraPose pose = ClientCameraSources.resolve(level, source.camera(), source.cameraId(), partialTick);
            if (pose != null) LOCAL_SOURCES.add(source);
            if (pose == null && source.cameraId() != null
                && !ClientCameraViewing.unavailable(source.cameraId()))
                pose = ClientCameraViewing.pose(source.cameraId(), partialTick);
            SOURCE_POSES.put(source, pose);
        }
        return SOURCE_POSES.get(source);
    }

    /** Render before the main world pass, using visibility requests from its preceding frame. */
    public static void renderFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || isRenderingCamera()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        MonitorWall.clearRenderCache();
        if (level != minecraft.level) {
            reset();
            level = minecraft.level;
        }
        if (level == null || minecraft.player == null) return;
        if (suspended) return;
        try {
            renderRequested(minecraft, event);
        } catch (RuntimeException | LinkageError failure) {
            // A failed world pass or restore can leave shared state unsafe for the next camera.
            // Do not retry a failing third-party renderer every frame.
            suspended = true;
            LOGGER.error("Stage camera rendering suspended until world or resource reload", failure);
            ClientCameraViewing.reset();
        }
    }

    private static void renderRequested(Minecraft minecraft, TickEvent.RenderTickEvent event) {
        partialTick = event.renderTickTime;
        SOURCE_POSES.clear();
        LOCAL_SOURCES.clear();

        FAILED.retainAll(REQUESTED);
        REQUESTED.removeAll(FAILED);
        List<CameraSourceKey> cameras = ClientCameraViewing.selectSources();
        ClientCameraTerrain.retainSources(cameras);
        if (REQUESTED.isEmpty() && FEEDS.isEmpty()) return;
        List<FeedKey> active = new ArrayList<>();
        // Admit the same stable set as before (up to eight feeds), then divide the pixel
        // budget by requested area. Small, ordinary monitors get their full density first;
        // oversized monitors share what's left and keep their logical UV coordinates.
        List<FeedKey> candidates = REQUESTED.stream().filter(key -> cameras.contains(key.source()))
            .filter(key -> key.width() > 0 && key.height() > 0)
            .sorted(Comparator.comparing((FeedKey key) -> !FEEDS.containsKey(key))
                .thenComparingLong(key -> (long) key.width() * key.height()))
            .limit(MAX_FEEDS).toList();
        active.addAll(candidates);
        REQUESTED.clear();

        int maxTexture = RenderSystem.maxSupportedTextureSize();
        Map<FeedKey, AllocationSize> allocations = allocateSizes(active, maxTexture);
        Iterator<Map.Entry<FeedKey, Feed>> iterator = FEEDS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<FeedKey, Feed> entry = iterator.next();
            AllocationSize size = allocations.get(entry.getKey());
            if (size == null) {
                entry.getValue().free();
                iterator.remove();
            } else {
                // Free every changed target before any replacement is allocated below, so
                // resizing never temporarily exceeds the global framebuffer budget.
                entry.getValue().resizeIfNeeded(size);
            }
        }
        if (active.isEmpty() || minecraft.isPaused()) {
            return;
        }

        long now = System.nanoTime();
        // Allocate a scheduling slot to every admitted size before limiting GPU work.
        // Otherwise already allocated feeds can permanently crowd out a new size.
        for (FeedKey key : active) FEEDS.computeIfAbsent(key, k -> new Feed(k, allocations.get(k)));
        active.removeIf(key -> {
            Feed feed = FEEDS.get(key);
            return feed.ready && now - feed.lastRender < FRAME_INTERVAL_NS;
        });
        if (active.isEmpty()) return;
        active.sort(Comparator.comparing((FeedKey key) -> FEEDS.get(key).ready)
            .thenComparingLong(key -> FEEDS.get(key).lastRender));
        int budget = CameraClientConfig.CAPTURES_PER_FRAME.get();
        List<Feed> completed = new ArrayList<>();
        int previousLight = RenderSystem.getShaderTexture(2);
        minecraft.getProfiler().push("shining_stage_cameras");
        renderingCamera = true;
        try (Cleanup profiler = minecraft.getProfiler()::pop;
             Cleanup target = () -> minecraft.getMainRenderTarget().bindWrite(true);
             Cleanup light = () -> RenderSystem.setShaderTexture(2, previousLight);
             CameraScene.State state = new CameraScene.State()) {
            for (FeedKey key : active) {
                if (budget == 0) break;
                ClientCameraSources.CameraPose cameraPose = resolveSource(key.source());
                if (cameraPose == null || cameraPose.range() == 0) continue;
                Feed feed = FEEDS.get(key);
                try {
                    feed.allocate();
                } catch (RuntimeException failure) {
                    // Only target allocation is local to one size. Cleanup failures abort the batch.
                    LOGGER.error("Unable to allocate stage camera target for {}", key, failure);
                    minecraft.getMainRenderTarget().bindWrite(true);
                    feed.free();
                    FAILED.add(key);
                    if (allocations.keySet().stream().noneMatch(other ->
                            other.source().equals(key.source()) && !FAILED.contains(other))) {
                        ClientCameraViewing.stopRenewing(key.source());
                    }
                    continue;
                }
                budget--;
                prepareCameraView(minecraft, cameraPose);
                CameraScene.render(minecraft, feed.back, observer, cameraPose, partialTick,
                    (float) key.width() / key.height());
                completed.add(feed);
            }
        } finally {
            renderingCamera = false;
        }

        // Publish only after every shared scope closed. An aborted batch cannot publish on a later frame.
        for (Feed feed : completed) {
            RenderTarget previous = feed.front;
            feed.front = feed.back;
            feed.back = previous;
            feed.lastRender = now;
            feed.ready = true;
        }
    }

    // Try-with-resources attempts every restore and preserves suppressed failures.
    @FunctionalInterface
    private interface Cleanup extends AutoCloseable {
        @Override void close();
    }

    /** World changes/logout/resource reloads must not retain images or GL allocations. */
    public static void reset() {
        MonitorWall.clearRenderCache();
        FEEDS.values().forEach(Feed::free);
        FEEDS.clear();
        FAILED.clear();
        suspended = false;
        ClientCameraTerrain.release();
        CameraScene.reset();
        REQUESTED.clear();
        SOURCE_POSES.clear();
        LOCAL_SOURCES.clear();
        ClientCameraViewing.reset();
        MonitorBindingOutliner.reset();
        observer = null;
        lightTick = Long.MIN_VALUE;
        level = null;
    }

    /** A tiled wall loses eight pixels at each outside edge. Only screen_single uses a 56px square. */
    public static int pixelSize(int blocks, int otherAxisBlocks) {
        return blocks == 1 && otherAxisBlocks == 1 ? 56 : blocks * PIXELS_PER_BLOCK - 16;
    }

    public static int pixelOffset(int tile) {
        return tile == 0 ? 0 : tile * PIXELS_PER_BLOCK - 8;
    }

    /**
     * The budget counts allocated target pixels, not bytes: each pixel has color and depth
     * attachments in both front/back targets (about 16 bytes total).
     * Dimensions only change when the active request set
     * or a request's logical dimensions change.
     */
    private static Map<FeedKey, AllocationSize> allocateSizes(List<FeedKey> active, int maxTexture) {
        Map<FeedKey, AllocationSize> result = new HashMap<>();
        long remaining = MAX_TARGET_PIXELS;
        int remainingCount = active.size();
        for (FeedKey key : active.stream()
            .sorted(Comparator.comparingLong(key -> (long) key.width() * key.height())).toList()) {
            long requestedArea = (long) key.width() * key.height();
            long fairShare = remainingCount == 0 ? 0 : remaining / remainingCount;
            long allowedArea = Math.min(requestedArea, fairShare);
            double scale = Math.min(1.0, Math.sqrt((double) allowedArea / requestedArea));
            scale = Math.min(scale, (double) maxTexture / key.width());
            scale = Math.min(scale, (double) maxTexture / key.height());
            int width = Math.max(1, (int) Math.floor(key.width() * scale));
            int height = Math.max(1, (int) Math.floor(key.height() * scale));
            while ((long) width * height > allowedArea || width > maxTexture || height > maxTexture) {
                if (width >= height && width > 1) width--;
                else if (height > 1) height--;
                else break;
            }
            result.put(key, new AllocationSize(width, height));
            remaining -= (long) width * height;
            remainingCount--;
        }
        return result;
    }

    private record AllocationSize(int width, int height) {
    }

    private record FeedKey(CameraSourceKey source, int width, int height) {
    }

    private static final class Feed {
        private final FeedKey key;
        private int targetWidth;
        private int targetHeight;

        private Feed(FeedKey key, AllocationSize size) {
            this.key = key;
            this.targetWidth = size.width();
            this.targetHeight = size.height();
        }

        @Nullable private RenderTarget front;
        @Nullable private RenderTarget back;
        private final RenderType screenType = MonitorRenderTypes.createScreenType(
            () -> front == null ? 0 : front.getColorTextureId());
        private long lastRender;
        private boolean ready;

        private void allocate() {
            if (front == null) front = new TextureTarget(targetWidth, targetHeight, true, Minecraft.ON_OSX);
            if (back == null) back = new TextureTarget(targetWidth, targetHeight, true, Minecraft.ON_OSX);
        }

        private void resizeIfNeeded(AllocationSize size) {
            if (targetWidth == size.width() && targetHeight == size.height()) return;
            free();
            targetWidth = size.width();
            targetHeight = size.height();
            lastRender = 0;
        }

        private void free() {
            ready = false;
            if (front == null && back == null) return;
            // destroyBuffers binds framebuffer 0. Losing the last visible screen can free both
            // textures without another capture to rebind the player's framebuffer this frame.
            int read = GlStateManager._getInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int draw = GlStateManager._getInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            try {
                if (front != null) front.destroyBuffers();
                if (back != null) back.destroyBuffers();
                front = back = null;
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            }
        }
    }
}
