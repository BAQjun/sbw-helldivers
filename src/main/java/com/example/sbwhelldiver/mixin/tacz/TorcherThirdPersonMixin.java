package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.TorcherVisual;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.particle.ThirdPersonMuzzleParticleManager", remap = false)
public abstract class TorcherThirdPersonMixin {
    @Inject(method = "onMuzzleRendered", at = @At("HEAD"), require = 0)
    private static void helldivers$thirdPerson(net.minecraft.world.entity.LivingEntity shooter,
                                                org.joml.Matrix4f world, CallbackInfo ci) {
        TorcherVisual.thirdPerson(shooter, world);
    }
}
