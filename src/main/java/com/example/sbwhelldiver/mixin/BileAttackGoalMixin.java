package com.example.sbwhelldiver.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.termicraft.entity.MeleeTerminid$AttackGoal", remap = false)
abstract class BileAttackGoalMixin {
    @Unique private Entity helldivers$mob;
    @Unique private long helldivers$secondAt = -1;
    @Unique private long helldivers$readyAt;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void helldivers$bind(@Coerce Entity mob, CallbackInfo ci) {
        helldivers$mob = mob;
    }

    @Unique private boolean helldivers$isSpewer() {
        return helldivers$mob != null && BuiltInRegistries.ENTITY_TYPE.getKey(helldivers$mob.getType())
                .getPath().equals("bile_spewer");
    }

    @ModifyConstant(method = "tick", constant = @Constant(intValue = 2), require = 0)
    private int helldivers$sprayPeriod(int original) {
        return helldivers$isSpewer() ? 5 : original;
    }

    @ModifyConstant(method = "tick", constant = @Constant(intValue = 45), require = 0)
    private int helldivers$sprayDelay(int original) {
        // readyAt already includes the original 106 tick clip.
        return helldivers$isSpewer() ? 16 + 50 + 130 - 106 : original;
    }

    @ModifyExpressionValue(method = "tickBileSpewerMortarGoal", require = 0,
            at = @At(value = "FIELD", opcode = 180, target = "Lcom/termicraft/entity/MeleeTerminid;bileMortarShotFired:Z"))
    private boolean helldivers$burst(boolean fired) {
        if (helldivers$mob == null) return fired;
        long now = helldivers$mob.level().getGameTime();
        if (!fired) {
            helldivers$secondAt = now + 10;
        } else if (now != helldivers$secondAt) {
            return true;
        } else {
            helldivers$secondAt = -1;
        }
        // Launch through the native shot path. The next burst has a 12 tick windup.
        helldivers$readyAt = now + 300 - 12;
        return false;
    }

    @ModifyExpressionValue(method = "tickBileSpewerMortarGoal", require = 0,
            at = @At(value = "FIELD", opcode = 180, target = "Lcom/termicraft/entity/MeleeTerminid;bileMortarReloadTicks:I"))
    private int helldivers$reload(int ticks) {
        if (helldivers$mob == null) return ticks;
        long remaining = helldivers$readyAt - helldivers$mob.level().getGameTime();
        return remaining > ticks ? (int) remaining : ticks;
    }
}
