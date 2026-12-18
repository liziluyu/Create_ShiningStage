package com.shiningstage.create_shining_stage.compat.armourers_workshop;

import java.lang.reflect.Method;

import com.shiningstage.create_shining_stage.CreateShiningStage;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import net.minecraftforge.fml.ModList;

/** Optional bridge for Armourer's Workshop embedded item skins. */
public final class ArmourersWorkshopCompat {
    private static final boolean LOADED = ModList.get().isLoaded("armourers_workshop");
    private static final String BASE = "moe.plushie.armourers_workshop.";
    private static Api api;
    private static boolean unavailable;

    private ArmourersWorkshopCompat() {}

    /**
     * Treat this display as a held item even when AW disables its standalone embedded renderer.
     * Its render hook still owns skin loading, transforms, paint and replacement of the base item.
     */
    public static void prepareEmbeddedModel(ItemStack stack, Level level, BakedModel model) {
        if (!LOADED || unavailable) return;
        try {
            Api aw = api();
            Object models = aw.modelsOf.invoke(null, stack);
            if (aw.modelsGet.invoke(models, model) != null) return;

            Object descriptor = aw.descriptorOf.invoke(null, stack);
            if ((boolean) aw.descriptorIsEmpty.invoke(descriptor)) return;

            Object embedded = aw.fromComponent.invoke(null, null, level, descriptor, stack);
            aw.modelsPut.invoke(models, model, embedded);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            unavailable = true;
            CreateShiningStage.LOGGER.warn("Armourer's Workshop item skin compatibility is unavailable; using normal item rendering", e);
        }
    }

    private static Api api() throws ReflectiveOperationException {
        if (api == null) api = new Api();
        return api;
    }

    private static final class Api {
        private final Method descriptorOf;
        private final Method descriptorIsEmpty;
        private final Method modelsOf;
        private final Method modelsGet;
        private final Method modelsPut;
        private final Method fromComponent;

        private Api() throws ReflectiveOperationException {
            ClassLoader loader = ArmourersWorkshopCompat.class.getClassLoader();
            Class<?> descriptor = Class.forName(BASE + "core.skin.SkinDescriptor", false, loader);
            Class<?> models = Class.forName(BASE + "core.client.model.EmbeddedItemModels", false, loader);
            Class<?> embedded = Class.forName(BASE + "core.client.model.EmbeddedItemModel", false, loader);

            descriptorOf = descriptor.getMethod("of", ItemStack.class);
            descriptorIsEmpty = descriptor.getMethod("isEmpty");
            modelsOf = models.getMethod("of", ItemStack.class);
            modelsGet = models.getMethod("get", BakedModel.class);
            modelsPut = models.getMethod("put", BakedModel.class, embedded);
            fromComponent = embedded.getMethod("fromComponent",
                net.minecraft.world.entity.LivingEntity.class, Level.class, descriptor, ItemStack.class);
        }
    }
}
