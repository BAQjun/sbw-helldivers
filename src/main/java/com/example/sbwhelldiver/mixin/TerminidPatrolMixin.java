package com.example.sbwhelldiver.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.termicraft.worldgen.patrol.TerminidPatrolBehavior", remap = false)
public abstract class TerminidPatrolMixin {
    @Unique private static final ThreadLocal<Mob> helldivers$recipient = new ThreadLocal<>();

    // NeoForge fires LivingChangeTargetEvent before the new target is committed.
    // Checking getTarget() alone cannot break the A -> B -> A cycle.
    @Redirect(method = "alertWholePatrol", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"))
    private static void helldivers$shareOnce(Mob member, LivingEntity target) {
        Mob previous = helldivers$recipient.get();
        helldivers$recipient.set(member);
        try {
            member.setTarget(target);
        } finally {
            if (previous == null) helldivers$recipient.remove();
            else helldivers$recipient.set(previous);
        }
    }

    @Inject(method = "onTargetChange", at = @At("HEAD"), cancellable = true, require = 0)
    private static void helldivers$skipEcho(LivingChangeTargetEvent event, CallbackInfo ci) {
        if (event.getEntity() == helldivers$recipient.get()) ci.cancel();
    }
}
