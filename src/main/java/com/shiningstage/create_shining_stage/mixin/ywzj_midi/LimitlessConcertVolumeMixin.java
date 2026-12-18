package com.shiningstage.create_shining_stage.mixin.ywzj_midi;

import com.shiningstage.create_shining_stage.compat.ywzj_midi.LimitlessConcertCompat;

import net.minecraft.world.entity.LivingEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.ywzj.midi.network.handler.ChangeNoteHandler", remap = false)
public abstract class LimitlessConcertVolumeMixin {
    @Inject(method = "broadcastNote", at = @At("HEAD"), remap = false, require = 0)
    private static void createShiningStage$relayVolume(LivingEntity sender, @Coerce Object message,
                                                      boolean fromClient, CallbackInfo ci) {
        LimitlessConcertCompat.onVolume(sender, message);
    }
}
