package com.shiningstage.create_shining_stage.mixin.camera.dh;

import com.shiningstage.create_shining_stage.compat.distanthorizons.DhTemporalHooks;
import org.objectweb.asm.tree.MethodInsnNode;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Keeps the optional Distant Horizons target out of launch when DH is absent. */
public final class DhMixinPlugin implements IMixinConfigPlugin {
    private static final boolean DH_PRESENT = FMLLoader.getLoadingModList().getModFileById("distanthorizons") != null;

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return DH_PRESENT;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName,
                         IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName,
                          IMixinInfo mixinInfo) {
        if (mixinClassName.endsWith(".DistantHorizonsTemporalJitterMixin")) {
            DhTemporalHooks.record(true, calls(targetClass, "keepMainFrameIndex")
                && calls(targetClass, "disableCameraJitter"));
        } else if (mixinClassName.endsWith(".DistantHorizonsTemporalAaMixin")) {
            DhTemporalHooks.record(false, calls(targetClass, "skipCameraTaa"));
        }
    }

    // Optional injections can merge a handler without inserting a call to it.
    private static boolean calls(ClassNode target, String handler) {
        for (var method : target.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && target.name.equals(call.owner)
                    && call.name.contains("createShiningStage$" + handler)) return true;
            }
        }
        return false;
    }
}
