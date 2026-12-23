package com.example.sbwhelldiver.mixin;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class TerminidHealthMixin {
    // 6500 x 0.16 exceeds the vanilla ranged attribute by 16 HP. Do not raise the global cap.
    @Inject(method = "getMaxHealth", at = @At("RETURN"), cancellable = true)
    private void helldivers$terminidHealth(CallbackInfoReturnable<Float> result) {
        if (result.getReturnValueF() != 1024f) return;
        LivingEntity mob = (LivingEntity)(Object)this;
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (!key.getNamespace().equals("termicraft") ||
                !(key.getPath().equals("bile_titan") || key.getPath().equals("dragonroach"))) return;
        var health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getBaseValue() == 1040.0 && health.getModifiers().isEmpty()) {
            result.setReturnValue(1040f);
        }
    }
}
