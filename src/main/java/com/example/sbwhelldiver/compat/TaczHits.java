package com.example.sbwhelldiver.compat;

import com.example.sbwhelldiver.entity.AbstractHellpodEntity;
import com.example.sbwhelldiver.entity.AntiPersonnelMineEntity;
import com.example.sbwhelldiver.entity.GrenadierWallPanelEntity;
import com.example.sbwhelldiver.entity.ShieldInterception;
import com.tacz.guns.entity.EntityKineticBullet.EntityResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Called exclusively by optional TACZ mixins, never by the normal mod bootstrap. */
public final class TaczHits {
    private TaczHits() {}

    public static boolean isStructure(Entity entity) {
        return entity instanceof AbstractHellpodEntity || entity instanceof GrenadierWallPanelEntity
                || entity instanceof AntiPersonnelMineEntity;
    }

    private static EntityResult withoutHeadshot(EntityResult result) {
        return result != null && isStructure(result.getEntity())
                ? new EntityResult(result.getEntity(), result.getHitPos(), false) : result;
    }

    private static EntityResult shieldEntry(Projectile bullet, Vec3 from, Vec3 to) {
        if (!(bullet.level() instanceof ServerLevel level) || bullet.isRemoved()) return null;
        // The ray has already been clipped by TACZ's own block/material rules.
        var impact = ShieldInterception.INSTANCE.findImpact(level, bullet, from, to);
        return impact == null ? null : new EntityResult(impact.getTarget(), impact.getLocation(), false);
    }

    public static EntityResult single(Projectile bullet, Vec3 from, Vec3 to, EntityResult original) {
        if (!(bullet instanceof TaczBulletAccess)) return original;
        EntityResult shield = shieldEntry(bullet, from, to);
        if (shield != null && (original == null || from.distanceToSqr(shield.getHitPos()) < from.distanceToSqr(original.getHitPos())))
            return shield;
        return withoutHeadshot(original);
    }

    public static List<EntityResult> multiple(Projectile bullet, Vec3 from, Vec3 to, List<EntityResult> original) {
        if (!(bullet instanceof TaczBulletAccess)) return original;
        List<EntityResult> hits = new ArrayList<>();
        for (EntityResult result : original) hits.add(withoutHeadshot(result));
        EntityResult shield = shieldEntry(bullet, from, to);
        if (shield != null) hits.add(shield);
        // TACZ sorts and processes these hits, preserving creatures before the shield.
        return hits;
    }

    public static boolean absorb(Projectile bullet, EntityHitResult hit) {
        if (!ShieldInterception.INSTANCE.absorbImpact(bullet, hit.getEntity(), hit.getLocation())) return false;
        bullet.setPos(hit.getLocation());
        ShieldInterception.INSTANCE.detonateImpact(bullet, hit.getLocation());
        return true;
    }
}
