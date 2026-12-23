package com.example.sbwhelldiver.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.registries.BuiltInRegistries;

@Pseudo
@Mixin(targets = "com.termicraft.entity.MeleeTerminid", remap = false)
abstract class BileSprayMixin {
    @ModifyReturnValue(method = "attackAge", at = @At("RETURN"), require = 0)
    private float helldivers$sprayWindow(float age) {
        // Preserve windup and recovery, skip the last 30 spray ticks on both sides.
        if (age < 66) return age;
        Entity mob = (Entity)(Object)this;
        return BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath().equals("bile_spewer")
                ? age + 30 : age;
    }
}
