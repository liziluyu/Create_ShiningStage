package com.shiningstage.create_shining_stage.monitor;

import java.util.UUID;

import com.shiningstage.create_shining_stage.registry.ModBlocks;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Lets a camera item select a monitor captured by a moving Create contraption. */
public final class MonitorMovingInteractionBehaviour extends MovingInteractionBehaviour {
    @Override
    public boolean handlePlayerInteraction(Player player, InteractionHand activeHand, BlockPos localPos,
                                           AbstractContraptionEntity entity) {
        if (activeHand == InteractionHand.OFF_HAND || !player.getItemInHand(activeHand).is(ModBlocks.CAMERA_ITEM.get()))
            return false;
        if (player.level().isClientSide) return true;
        var info = entity.getContraption().getBlocks().get(localPos);
        if (info == null || !info.state().is(ModBlocks.MONITOR.get())) return false;

        var tag = info.nbt() == null ? new net.minecraft.nbt.CompoundTag() : info.nbt().copy();
        UUID id = tag.hasUUID("MonitorId") ? tag.getUUID("MonitorId") : UUID.randomUUID();
        tag = MonitorBinding.withMonitorId(tag, id, localPos, info.state());
        var updated = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(
            localPos, info.state(), tag);
        entity.setBlock(localPos, updated);
        MonitorBinding.syncVirtualBlock(entity, localPos, tag);

        BlockPos worldPos = BlockPos.containing(entity.toGlobalVector(Vec3.atCenterOf(localPos), 1));
        var cameraStack = player.getItemInHand(activeHand);
        if (!MonitorSelections.toggle(cameraStack,
            new MonitorSelections.Selection(GlobalPos.of(entity.level().dimension(), worldPos), id),
            MonitorBinding.mountedWallIds(new MonitorBinding.Target(null, entity, localPos, updated)))) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "block.create_shining_stage.monitor.selection_limit", MonitorSelections.MAX_SELECTIONS), true);
            return true;
        }
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
            "block.create_shining_stage.monitor.selected", MonitorSelections.get(cameraStack).size()), true);
        return true;
    }
}
