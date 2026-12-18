package com.shiningstage.create_shining_stage.compat.farsight_view;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/** Optional adapter for Farsight's on-disk chunk preview cache. */
public final class FarsightPreview {
    private static final String MOD = "farsight_view";
    private static final String MOD_CLASS = "com.farsight.FarsightMod";
    private static final String MANAGER = "com.farsight.preview.PreviewRegionFileManager";
    private static final String REGION = "com.farsight.preview.PreviewRegionFile";
    private static final Access ACCESS = findAccess();

    private FarsightPreview() {}

    public static int readsPerTick() {
        Access a = ACCESS;
        if (a == null || Minecraft.getInstance().getCurrentServer() == null) return 0;
        try {
            Object common = a.getCommonConfig.invoke(a.configField.get(null));
            if (common == null || !a.enablePreview.getBoolean(common)) return 0;
            return Math.max(1, Math.min(8, a.loadSpeed.getInt(common)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return 0;
        }
    }

    public static CompletableFuture<ClientboundLevelChunkWithLightPacket> read(ClientLevel level, long key) {
        Access a = ACCESS;
        if (a == null || level == null || Minecraft.getInstance().getCurrentServer() == null) {
            return CompletableFuture.completedFuture(null);
        }
        try {
            return CompletableFuture.supplyAsync(() -> readCached(a, level, new ChunkPos(key)), a.ioExecutor)
                .completeOnTimeout(null, 2, TimeUnit.SECONDS);
        } catch (RejectedExecutionException unavailable) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private static ClientboundLevelChunkWithLightPacket readCached(Access a, ClientLevel level, ChunkPos pos) {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level != level || minecraft.getCurrentServer() == null) return null;
            Path path = (Path) a.pathFor.invoke(null, minecraft.gameDirectory.toPath(), level.dimension(), pos.x, pos.z);
            if (path == null || !Files.isRegularFile(path)) return null;
            return (ClientboundLevelChunkWithLightPacket) a.loadChunk.invoke(null, pos.x, pos.z, level);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Access findAccess() {
        if (!net.minecraftforge.fml.ModList.get().isLoaded(MOD)) return null;
        try {
            Class<?> mod = Class.forName(MOD_CLASS);
            Class<?> manager = Class.forName(MANAGER);
            Class<?> region = Class.forName(REGION);
            Field configField = mod.getField("config");
            Method getCommon = configField.getType().getMethod("getCommonConfig");
            Class<?> common = Class.forName("com.farsight.config.CommonConfiguration");
            Field enabled = common.getField("enableChunkPreview");
            Field speed = common.getField("previewChunkLoadSpeed");
            Method load = manager.getMethod("loadChunk", int.class, int.class, Level.class);
            Method path = region.getMethod("pathFor", Path.class, net.minecraft.resources.ResourceKey.class, int.class, int.class);
            // The preview region cache is mutable. Serialize reads with Farsight's own disk work.
            Field executor = manager.getDeclaredField("ioExecutor");
            executor.setAccessible(true);
            return new Access(configField, getCommon, enabled, speed, load, path, (Executor) executor.get(null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private record Access(Field configField, Method getCommonConfig, Field enablePreview, Field loadSpeed,
                         Method loadChunk, Method pathFor, Executor ioExecutor) {}
}
