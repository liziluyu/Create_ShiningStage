package com.shiningstage.create_shining_stage.monitor;

import com.shiningstage.create_shining_stage.registry.ModBlocks;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import net.minecraft.client.Minecraft;

/** Client-only application of captured monitor BE NBT updates. */
final class MonitorBindingClient {
    private MonitorBindingClient() {}

    static void apply(MonitorBinding.MonitorBlockDataPayload payload) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(payload.entityId()) instanceof AbstractContraptionEntity entity)) return;
        var contraption = entity.getContraption();
        if (contraption == null) return;
        var oldInfo = contraption.getBlocks().get(payload.localPos());
        if (oldInfo == null || !oldInfo.state().is(ModBlocks.MONITOR.get())) return;
        contraption.getBlocks().put(payload.localPos(), new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(
            payload.localPos(), oldInfo.state(), payload.nbt().copy()));
        var be = entity.getContraption().getBlockEntityClientSide(payload.localPos());
        if (be instanceof MonitorBlockEntity) be.loadWithComponents(payload.nbt(), level.registryAccess());
        MonitorWall.clearRenderCache();
    }
}
