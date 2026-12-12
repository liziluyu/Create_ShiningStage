package com.shiningstage.create_shining_stage.position_zero;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;

/** Draws the stored item with a fixed right-hand display pose as a downward thrusting marker. */
public class PositionZeroRenderer implements BlockEntityRenderer<PositionZeroBlockEntity> {
    /** Fixed virtual grip height; held-item models keep their own hand offsets and scale. */
    private static final float GRIP_HEIGHT = 11f / 16f;
    private static final float DISPLAY_SCALE = 0.88f;
    private static final float WRIST_TILT = 10f;
    /** Move the marker toward the side the placed block faces, in world-space block units. */
    private static final float PLAYERWARD_OFFSET = 1f / 8f;

    public PositionZeroRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(PositionZeroBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int packedLight, int packedOverlay) {
        if (be.getStored().isEmpty()) return;
        pose.pushPose();
        Direction facing = be.getBlockState().getValue(PositionZeroBlock.FACING);
        pose.translate(0.5 + facing.getStepX() * PLAYERWARD_OFFSET, GRIP_HEIGHT,
            0.5 + facing.getStepZ() * PLAYERWARD_OFFSET);
        float facingYaw = switch (facing) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        };
        pose.mulPose(Axis.YP.rotationDegrees(facingYaw));
        // Turn a virtual right-hand grip upside down. Vanilla held swords leave the blade tilted
        // about 10 degrees in the YZ plane; this wrist tilt straightens it before the half turn.
        pose.mulPose(Axis.ZP.rotationDegrees(180));
        pose.mulPose(Axis.XP.rotationDegrees(WRIST_TILT));
        pose.scale(DISPLAY_SCALE, DISPLAY_SCALE, DISPLAY_SCALE);
        Minecraft.getInstance().getItemRenderer().renderStatic(be.getStored(), ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
            packedLight, packedOverlay, pose, buffers, be.getLevel(), 0);
        pose.popPose();
    }
}
