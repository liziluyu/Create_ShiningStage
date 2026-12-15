package com.shiningstage.create_shining_stage.mixin.camera;

import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FogRenderer.class)
public interface FogRendererAccessor {
    @Accessor("targetBiomeFog")
    static int getTargetBiomeFog() { throw new AssertionError(); }

    @Accessor("targetBiomeFog")
    static void setTargetBiomeFog(int value) { throw new AssertionError(); }

    @Accessor("previousBiomeFog")
    static int getPreviousBiomeFog() { throw new AssertionError(); }

    @Accessor("previousBiomeFog")
    static void setPreviousBiomeFog(int value) { throw new AssertionError(); }

    @Accessor("biomeChangedTime")
    static long getBiomeChangedTime() { throw new AssertionError(); }

    @Accessor("biomeChangedTime")
    static void setBiomeChangedTime(long value) { throw new AssertionError(); }
}
