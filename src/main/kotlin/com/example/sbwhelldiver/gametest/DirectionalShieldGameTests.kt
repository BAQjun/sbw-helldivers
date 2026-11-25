package com.example.sbwhelldiver.gametest

import com.atsuishio.superbwarfare.data.gun.GunData
import com.example.sbwhelldiver.entity.ShieldInterception
import com.example.sbwhelldiver.entity.ItemDeliveryHellpodEntity
import com.example.sbwhelldiver.entity.AbstractHellpodEntity
import net.minecraft.nbt.CompoundTag
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.item.DirectionalShield
import com.example.sbwhelldiver.stratagem.Stratagems
import com.example.sbwhelldiver.survival.TacticalTerminalOffers
import com.mojang.authlib.GameProfile
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.minecraftforge.common.util.FakePlayerFactory
import net.minecraftforge.gametest.GameTestHolder
import net.minecraftforge.gametest.PrefixGameTestTemplate
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.ai.behavior.warden.SonicBoom
import net.minecraft.world.entity.ai.memory.MemoryModuleType
import net.minecraftforge.common.util.FakePlayer
import java.util.UUID

@GameTestHolder("sbw_helldiver_shield")
@PrefixGameTestTemplate(false)
object DirectionalShieldGameTests {
    @JvmStatic
    @GameTest(template = "shield_test")
    fun aDeployedDomeAbsorbsAnExternalBlast(h: GameTestHelper) {
        val anchor = h.absolutePos(BlockPos(16, 240, 16))
        h.level.getChunk(anchor)
        val center = Vec3.atBottomCenterOf(anchor)
        val dome = ModEntities.SHIELD_GENERATOR.get().create(h.level)!!
        dome.setPos(center)
        val state = dome.saveWithoutId(CompoundTag())
        state.putInt("HellpodPhase", AbstractHellpodEntity.Phase.ACTIVE.ordinal)
        state.putDouble("HellpodRestY", dome.y)
        state.putBoolean("HellpodCapReleased", true)
        dome.load(state)
        h.level.addFreshEntity(dome)
        val radius = com.example.sbwhelldiver.entity.ShieldGeneratorEntity.RADIUS
        val shieldCenter = dome.shieldCenter()
        val bystander = EntityType.PIG.create(h.level)!!
        bystander.setPos(shieldCenter.add(radius - 1.5, 0.0, 0.0))
        h.level.addFreshEntity(bystander)
        val health = dome.shieldHealth
        val origin = shieldCenter.add(radius + .25, 0.0, 0.0)
        h.level.explode(null, origin.x, origin.y, origin.z, 3f, Level.ExplosionInteraction.NONE)
        h.assertTrue(dome.shieldHealth < health && bystander.health == bystander.maxHealth,
            "A live stationary shield must absorb an external blast and protect the area inside")
        bystander.discard()
        dome.discard()
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "shield_test")
    fun interceptsOnlyIncomingRoundsWhileAimingAndRecharges(h: GameTestHelper) {
        val player = FakePlayerFactory.get(h.level, GameProfile(UUID.randomUUID(), "DirectionalShieldQA"))
        val anchor = h.absolutePos(BlockPos(16, 240, 16))
        h.level.getChunk(anchor)
        player.setPos(Vec3.atBottomCenterOf(anchor))
        val shield = ItemStack(ModItems.DIRECTIONAL_SHIELD.get())
        player.setItemSlot(EquipmentSlot.OFFHAND, shield)
        fun arm(gun: String, aiming: Boolean) {
            val item = BuiltInRegistries.ITEM.get(ResourceLocation("superbwarfare", gun))
            val stack = ItemStack(item)
            GunData.from(stack).zooming.set(aiming)
            player.setItemSlot(EquipmentSlot.MAINHAND, stack)
        }

        val surface = DirectionalShield.surface(player)
        fun shoot(amount: Float, x: Double = 0.0, incoming: Boolean = true, y: Double = 0.0): Boolean {
            val side = if (incoming) 1.0 else -1.0
            val round = ModEntities.SENTRY_BULLET.get().create(h.level)!!
            round.setPos(surface.point(x, y).add(surface.forward.scale(3 * side)))
            round.deltaMovement = surface.forward.scale(-6 * side)
            round.setDamage(amount)
            return ShieldInterception.intercept(round, emptyList(), listOf(player)) && round.isRemoved
        }

        arm("mp_443", false)
        h.assertTrue(!shoot(25f), "Pistol hip fire must leave the shield stowed")
        arm("ak_12", true)
        h.assertTrue(!shoot(25f), "Rifle aim must leave the shield stowed")
        arm("mp_443", true)
        h.assertTrue(DirectionalShield.active(player), "Fixture must equip a recognized aiming pistol")
        h.assertTrue(!shoot(25f, incoming = false), "The shield must let outbound shots through")
        h.assertTrue(!shoot(25f, x = 2.5), "A round outside the honeycomb edge must pass through")
        val headTop = player.boundingBox.maxY + .05 - surface.center.y
        val headEdge = player.bbWidth / 2.0
        h.assertTrue(listOf(-headEdge, 0.0, headEdge).all { shoot(0f, x = it, y = headTop) },
            "The raised shield must cover the full width of the player's head with clearance above it")
        for (pitch in listOf(-15f, 15f)) {
            player.xRot = pitch
            val tilted = DirectionalShield.surface(player)
            for (x in listOf(-headEdge, 0.0, headEdge)) {
                val headLine = surface.point(x, headTop)
                h.assertTrue(tilted.entry(headLine.add(surface.forward.scale(3.0)),
                    headLine.subtract(surface.forward.scale(3.0))) != null,
                    "Tilting aim slightly must keep the head covered against horizontal fire")
            }
        }
        player.xRot = 0f
        h.assertTrue(!shoot(0f, y = 1.1), "A round above the honeycomb edge must pass through")
        val shinHeight = player.y + .45 - surface.center.y
        h.assertTrue(listOf(-headEdge, 0.0, headEdge).none { shoot(0f, x = it, y = shinHeight) },
            "The shield must leave the lower legs exposed")
        h.assertTrue(shoot(10f), "Aimed pistol must deploy the shield against fast incoming fire")

        val bystander = EntityType.PIG.create(h.level)!!
        bystander.setPos(player.position())
        h.level.addFreshEntity(bystander)
        val rocket = ModEntities.SENTRY_ROCKET.get().create(h.level)!!
        rocket.setDamage(5f)
        rocket.setExplosionDamage(8f)
        rocket.setExplosionRadius(4f)
        rocket.setPos(surface.center.add(surface.forward.scale(3.0)))
        rocket.deltaMovement = surface.forward.scale(-6.0)
        h.assertTrue(ShieldInterception.intercept(rocket, emptyList(), listOf(player)), "The shield must stop an explosive round")
        h.assertTrue(rocket.exploded && rocket.position().distanceToSqr(surface.center) < 1e-6,
            "An intercepted rocket must detonate on the shield surface")
        h.assertTrue(bystander.health < bystander.maxHealth, "The directional shield must leave the blast damage intact")
        bystander.discard()

        val now = h.level.gameTime
        val partial = DirectionalShield.charge(shield.copy())
        h.assertTrue(partial.health(now + 60) == 145f && partial.health(now + 61) == 147.5f &&
            partial.health(now + 66) == 160f, "Partial shield recharge must wait 3 seconds, then restore 2.5 per tick and charge only the direct impact")

        arm("mp_5", true)
        h.assertTrue(shoot(1500f), "An aimed SMG must hold the shield up and absorb the entire breaking hit")
        h.assertTrue(!shoot(1f), "The next hit must pass through the broken shield")
        val broken = DirectionalShield.charge(shield.copy())
        h.assertTrue(broken.health(now + 120) == 0f && broken.health(now + 121) == 2.5f &&
            broken.health(now + 184) == 160f, "A broken shield must wait 6 seconds before restoring health")
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "shield_test")
    fun interceptsSonicBoomOnlyAcrossTheRaisedFront(h: GameTestHelper) {
        var incomingDamage = 0f
        val player = object : FakePlayer(h.level, GameProfile(UUID.randomUUID(), "SonicShieldQA")) {
            override fun isInvulnerableTo(source: DamageSource): Boolean = false
            override fun hurt(source: DamageSource, amount: Float): Boolean {
                incomingDamage += amount
                return super.hurt(source, amount)
            }
        }
        val anchor = h.absolutePos(BlockPos(16, 240, 16))
        h.level.getChunk(anchor)
        player.setPos(Vec3.atBottomCenterOf(anchor))
        val shield = ItemStack(ModItems.DIRECTIONAL_SHIELD.get())
        player.setItemInHand(InteractionHand.OFF_HAND, shield)
        val warden = EntityType.WARDEN.create(h.level)!!
        warden.setPos(player.position().add(0.0, 0.0, 6.0))
        warden.brain.setMemory(MemoryModuleType.ATTACK_TARGET, player)

        fun attack() {
            val boom = SonicBoom()
            val now = h.level.gameTime
            warden.brain.eraseMemory(MemoryModuleType.SONIC_BOOM_COOLDOWN)
            warden.brain.eraseMemory(MemoryModuleType.SONIC_BOOM_SOUND_COOLDOWN)
            h.assertTrue(boom.tryStart(h.level, warden, now), "The Warden must be able to attack")
            warden.brain.eraseMemory(MemoryModuleType.SONIC_BOOM_SOUND_DELAY)
            boom.tickOrStop(h.level, warden, now)
        }

        player.startUsingItem(InteractionHand.OFF_HAND)
        attack()
        h.assertTrue(incomingDamage == 0f && player.deltaMovement == Vec3.ZERO,
            "Blocking the sonic boom must stop both damage and knockback")
        h.assertTrue(DirectionalShield.charge(shield).health(h.level.gameTime) == 150f,
            "Blocking the sonic boom must spend ten shield points")

        player.yRot = 180f
        attack()
        h.assertTrue(incomingDamage == 10f && player.deltaMovement.z < 0.0,
            "The wave from behind must still deal damage and knockback")
        h.assertTrue(DirectionalShield.charge(shield).health(h.level.gameTime) == 150f,
            "A wave passing behind the shield must not spend shield points")
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "shield_test")
    fun deploysFromEitherHandAndStowsOnRelease(h: GameTestHelper) {
        val player = FakePlayerFactory.get(h.level, GameProfile(UUID.randomUUID(), "ManualShieldQA"))
        val item = ModItems.DIRECTIONAL_SHIELD.get()
        for (hand in InteractionHand.entries) {
            val shield = ItemStack(item)
            player.setItemInHand(hand, shield)
            h.assertTrue(DirectionalShield.equipped(player) === shield && !DirectionalShield.active(player),
                "Holding the shield must expose its capacity with the shield stowed")
            h.assertTrue(item.use(h.level, player, hand).result.consumesAction() && DirectionalShield.active(player),
                "Using the shield in either hand must raise it")
            h.assertTrue(DirectionalShield.absorb(player, 12f, DirectionalShield.surface(player).center),
                "A manually raised shield must absorb hits")
            h.assertTrue(DirectionalShield.charge(shield).health(h.level.gameTime) == 148f,
                "Protection must spend the charge of the held shield")
            player.stopUsingItem()
            h.assertTrue(!DirectionalShield.active(player), "Releasing Use must stow the shield")
            player.setItemInHand(hand, ItemStack.EMPTY)
        }
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "shield_test")
    fun directionalShieldStratagemSendsAnItemPod(h: GameTestHelper) {
        val card = ItemStack(ModItems.DIRECTIONAL_SHIELD_STRATAGEM.get())
        val def = Stratagems.fromItem(card) ?: error("Directional shield card has no stratagem")
        h.assertTrue(TacticalTerminalOffers.byId[def.id] != null, "The shield must be available in the terminal")
        val marker = ModEntities.STRATAGEM_MARKER.get().create(h.level)!!
        val center = Vec3.atBottomCenterOf(h.absolutePos(BlockPos(1, 2, 1)))
        marker.setPos(center)
        marker.configure(def.dropId, 20, null)
        h.level.addFreshEntity(marker)
        h.succeedWhen {
            val pod = marker.podUUID?.let(h.level::getEntity) as? ItemDeliveryHellpodEntity
            h.assertTrue(pod?.item(ItemDeliveryHellpodEntity.Side.FRONT)?.item === ModItems.DIRECTIONAL_SHIELD.get(),
                "The beacon must send a shield on the standard item delivery rack")
            pod?.discard()
            marker.discard()
        }
    }

}
