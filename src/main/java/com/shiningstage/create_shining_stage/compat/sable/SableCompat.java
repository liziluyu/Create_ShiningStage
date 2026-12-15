package com.shiningstage.create_shining_stage.compat.sable;

import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** Entry points with no Sable types in their signatures; safe to load without Sable installed. */
public final class SableCompat {
    private static final boolean LOADED = ModList.get().isLoaded("sable");

    private SableCompat() {
    }

    public static double distanceSquared(Level level, Vec3 first, Vec3 second) {
        return LOADED ? SableIntegration.distanceSquared(level, first, second) : first.distanceToSqr(second);
    }

    public static Vec3 toWorldPosition(Level level, BlockPos owner, Vec3 position) {
        return LOADED ? SableIntegration.toWorldPosition(level, owner, position) : position;
    }

    public static Vec3 toRenderWorldPosition(Level level, BlockPos owner, Vec3 position, float partialTick) {
        return LOADED ? SableIntegration.toRenderWorldPosition(level, owner, position, partialTick) : position;
    }

    public static boolean isInPlotGrid(Level level, BlockPos position) {
        return LOADED && SableIntegration.isInPlotGrid(level, position);
    }

    public static void checkBlockLight(Level level, BlockPos position) {
        if (LOADED) {
            SableIntegration.checkBlockLight(level, position);
        } else {
            level.getLightEngine().checkBlock(position);
        }
    }

    static void trackExternalLights(Level level, BlockPos owner, Set<BlockPos> lights) {
        if (LOADED) {
            SableIntegration.trackExternalLights(level, owner, lights);
        }
    }
}
