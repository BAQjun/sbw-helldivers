package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.compat.TaczExplosionAccess;
import com.example.sbwhelldiver.entity.BastionEntity;
import com.atsuishio.superbwarfare.tools.OBB;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "com.tacz.guns.util.block.ProjectileExplosion", remap = false)
public abstract class TaczExplosionMixin implements TaczExplosionAccess {
    @Shadow @Final private float power;

    @Unique
    @Override public float helldivers$getBlastDamage() {
        return power;
    }

    // TaCZ measures non-living targets from their origin. The bow and stern
    // are farther from that point than an RPG's entire blast radius.
    @WrapOperation(method = "explode()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"), require = 0)
    private double helldivers$blastDistance(Entity target, Vec3 origin, Operation<Double> original) {
        return helldivers$hullDistance(target, origin, original);
    }

    @WrapOperation(method = "m_46061_()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;m_20238_(Lnet/minecraft/world/phys/Vec3;)D"), require = 0)
    private double helldivers$blastDistanceSrg(Entity target, Vec3 origin, Operation<Double> original) {
        return helldivers$hullDistance(target, origin, original);
    }

    @Unique
    private static double helldivers$hullDistance(Entity target, Vec3 origin, Operation<Double> original) {
        if (target instanceof BastionEntity tank) {
            Vector3d point = new Vector3d(origin.x, origin.y, origin.z);
            double nearest = Double.POSITIVE_INFINITY;
            for (OBB box : tank.getOBBs()) {
                nearest = Math.min(nearest, point.distanceSquared(OBB.getClosestPointOBB(point, box)));
            }
            if (Double.isFinite(nearest)) return nearest;
        }
        return original.call(target, origin);
    }
}
