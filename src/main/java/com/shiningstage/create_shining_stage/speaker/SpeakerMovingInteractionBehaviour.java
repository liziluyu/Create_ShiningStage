package com.shiningstage.create_shining_stage.speaker;

import com.shiningstage.create_shining_stage.set_top_box.VideoNetwork;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** The same view-only host approval as an installed speaker. */
public final class SpeakerMovingInteractionBehaviour extends MovingInteractionBehaviour {
    @Override public boolean handlePlayerInteraction(Player player, InteractionHand hand, BlockPos pos,
                                                       AbstractContraptionEntity entity) {
        if (!player.getItemInHand(hand).isEmpty()) return false;
        var info = entity.getContraption().getBlocks().get(pos);
        if (info == null || info.nbt() == null || !info.nbt().hasUUID("VideoSource")) return false;
        if (player instanceof ServerPlayer server && entity.level() == player.level()
                && entity.toGlobalVector(Vec3.atCenterOf(pos), 1).distanceToSqr(player.getEyePosition()) <= 64)
            VideoNetwork.inspectSpeakerSource(server, info.nbt().getUUID("VideoSource"));
        return true;
    }
}
