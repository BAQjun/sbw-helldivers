package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.tools.ParticleTool;
import com.atsuishio.superbwarfare.network.message.receive.ExplosionParticleMessage;
import com.example.sbwhelldiver.entity.HellbombAudio;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ParticleTool.class, remap = false)
abstract class HellbombExplosionAudioMixin {
    @Inject(method = "playExplosionSounds", at = @At("HEAD"), cancellable = true)
    private void sbwHelldiver$useHellbombSound(ParticleTool.ParticleType type, ServerLevel level, Vec3 pos,
                                              CallbackInfo callback) {
        if (HellbombAudio.replacesExplosionSound(level, pos)) callback.cancel();
    }

    @Redirect(method = "spawnExplosionParticles", at = @At(value = "INVOKE",
        target = "Lcom/atsuishio/superbwarfare/network/message/receive/ExplosionParticleMessage$Companion;"
            + "sendToNearbyPlayers(Lnet/minecraft/server/level/ServerLevel;"
            + "Lcom/atsuishio/superbwarfare/tools/ParticleTool$ParticleType;Lnet/minecraft/world/phys/Vec3;)V"))
    private static void sbwHelldiver$useHellbombParticles(ExplosionParticleMessage.Companion particles,
            ServerLevel level, ParticleTool.ParticleType type, Vec3 pos) {
        if (!HellbombAudio.replacesExplosionParticles(level, pos)) particles.sendToNearbyPlayers(level, type, pos);
    }
}
