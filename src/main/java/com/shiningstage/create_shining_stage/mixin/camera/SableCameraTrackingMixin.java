package com.shiningstage.create_shining_stage.mixin.camera;

import com.shiningstage.create_shining_stage.camera.CameraViewing;
import dev.ryanhcode.sable.SableConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Includes active remote camera viewpoints in Sable's ordinary sublevel tracking decision. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem", remap = false)
abstract class SableCameraTrackingMixin {
    @Inject(method = "shouldLoad", at = @At("RETURN"), cancellable = true, remap = false)
    private void shiningstage$trackRemoteCamera(Player player, Vector3dc subLevelPosition,
            CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || !(player instanceof ServerPlayer serverPlayer)) return;
        double trackingRange = SableConfig.SUB_LEVEL_TRACKING_RANGE.getAsDouble();
        Vec3 position = new Vec3(subLevelPosition.x(), subLevelPosition.y(), subLevelPosition.z());
        if (CameraViewing.isNearRemoteView(serverPlayer, position, trackingRange)) {
            cir.setReturnValue(true);
        }
    }
}
