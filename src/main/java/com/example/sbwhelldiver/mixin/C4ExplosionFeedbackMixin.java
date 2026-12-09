package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.event.LivingEventHandler;
import com.example.sbwhelldiver.entity.C4ChargeEntity;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** C4 confirms hits after its damage pass, once the target's final damage is known. */
@Mixin(value = LivingEventHandler.class, remap = false)
public abstract class C4ExplosionFeedbackMixin {
    @Inject(method = "renderDamageIndicator", at = @At("HEAD"), cancellable = true)
    private void helldivers$confirmC4DamageAfterImpact(LivingIncomingDamageEvent event, CallbackInfo callback) {
        if (event != null && event.getSource().getDirectEntity() instanceof C4ChargeEntity) {
            callback.cancel();
        }
    }
}
