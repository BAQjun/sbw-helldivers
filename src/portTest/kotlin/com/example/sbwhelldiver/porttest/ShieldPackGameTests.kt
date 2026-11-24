package com.example.sbwhelldiver.porttest

import com.example.sbwhelldiver.entity.ShieldInterception
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.item.ShieldPackCharge
import com.mojang.authlib.GameProfile
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.Entity
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.common.damagesource.DamageContainer
import java.util.UUID

@GameTestHolder("sbw_helldiver")
@PrefixGameTestTemplate(false)
object ShieldPackGameTests {
    @JvmStatic
    @GameTest(template = "port_test")
    fun singleHitIsAbsorbedAndRechargeDependsOnBreak(h: GameTestHelper) {
        val level = h.level
        val player = FakePlayerFactory.get(level, GameProfile(UUID.randomUUID(), "ShieldPackQA"))
        player.setGameMode(GameType.SURVIVAL)
        val pack = ItemStack(ModItems.SHIELD_PACK.get())
        player.setItemSlot(EquipmentSlot.CHEST, pack)
        val now = level.server.overworld().gameTime
        fun hit(amount: Float, source: DamageSource = level.damageSources().generic()): Boolean {
            val event = LivingIncomingDamageEvent(player, DamageContainer(source, amount))
            return NeoForge.EVENT_BUS.post(event).isCanceled
        }

        h.assertTrue(ShieldPackCharge.read(pack).health(now) == 25f, "A new shield must start at 25")
        h.assertTrue(hit(10f), "An intact shield must cancel damage to the wearer")
        val partial = ShieldPackCharge.read(pack.copy())
        h.assertTrue(partial.recoveryAt == now + 1200 && partial.health(now + 1200) == 15f,
            "An intact shield must wait 60 seconds before recharging")
        h.assertTrue(partial.health(now + 1201) == 16.25f && partial.health(now + 1208) == 25f,
            "Recovery must restore 1.25 points per tick and stop at 25")
        h.assertTrue(hit(1000f, level.damageSources().explosion(null as Entity?, null as Entity?)),
            "An intact personal shield must completely absorb an incoming blast, even if it breaks")
        h.assertTrue(!hit(1f), "The next hit must pass through the broken shield")
        val broken = ShieldPackCharge.read(pack.copy())
        h.assertTrue(broken.recoveryAt == now + 240 && broken.health(now + 240) == 0f,
            "A broken shield must wait 12 seconds before recharging")
        h.assertTrue(broken.health(now + 241) == 1.25f && broken.health(now + 260) == 25f,
            "The shield must return at the first point of recharge")
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY)
        h.assertTrue(!hit(1f), "An unequipped shield must never absorb hits")
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "port_test")
    fun travellingShieldInterceptsIncomingButNotOutgoingProjectiles(h: GameTestHelper) {
        val level = h.level
        val player = FakePlayerFactory.get(level, GameProfile(UUID.randomUUID(), "ShieldProjectileQA"))
        val pack = ItemStack(ModItems.SHIELD_PACK.get())
        player.setItemSlot(EquipmentSlot.CHEST, pack)
        val anchor = h.absolutePos(net.minecraft.core.BlockPos(3, 25, 3))
        player.setPos(Vec3.atBottomCenterOf(anchor))
        val center = ShieldPackCharge.center(player)
        val round = ModEntities.SENTRY_BULLET.get().create(level)!!
        round.setPos(center)
        round.setDamage(5f)
        round.deltaMovement = Vec3(5.0, 0.0, 0.0)
        h.assertTrue(!ShieldInterception.intercept(round, emptyList(), listOf(player)), "Shield blocked outgoing fire")
        round.setPos(center.add(-2.0, 0.0, 0.0))
        h.assertTrue(ShieldInterception.intercept(round, emptyList(), listOf(player)) && round.isRemoved,
            "Fast round crossed the personal shield")
        h.assertTrue(kotlin.math.abs(round.x - (center.x - ShieldPackCharge.RADIUS)) < .0001,
            "Round should stop at the shield surface")
        h.assertTrue(ShieldPackCharge.read(pack).storedHealth == 20f, "Projectile did not consume its damage")
        h.succeed()
    }
}
