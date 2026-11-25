package com.example.sbwhelldiver.porttest

import com.atsuishio.superbwarfare.data.gun.GunData
import com.example.sbwhelldiver.entity.ShieldInterception
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.item.BallisticShield
import com.example.sbwhelldiver.item.DirectionalShield
import com.mojang.authlib.GameProfile
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayer
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import java.util.UUID

@GameTestHolder("sbw_helldiver")
@PrefixGameTestTemplate(false)
object BallisticShieldGameTests {
    private fun <P : Player> equipShield(h: GameTestHelper, player: P): P {
        val anchor = h.absolutePos(BlockPos(16, 240, 16))
        h.level.getChunk(anchor)
        player.setPos(Vec3.atBottomCenterOf(anchor))
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack(ModItems.BALLISTIC_SHIELD.get()))
        return player
    }

    @JvmStatic
    @GameTest(template = "port_test")
    fun frontalBlockingConsumesDamageWithoutDurability(h: GameTestHelper) {
        val player = equipShield(h, h.makeMockPlayer(GameType.SURVIVAL))
        val stack = player.offhandItem
        val attacker = h.makeMockPlayer(GameType.SURVIVAL)
        val forward = player.getViewVector(1f)
        fun strike(amount: Float, front: Boolean) {
            attacker.setPos(player.position().add(forward.scale(if (front) 2.0 else -2.0)))
            player.invulnerableTime = 0
            player.hurt(h.level.damageSources().playerAttack(attacker), amount)
        }
        h.assertTrue(!stack.isDamageableItem, "The shield must not have vanilla durability")
        h.assertTrue(stack.use(h.level, player, InteractionHand.OFF_HAND).result.consumesAction(),
            "The shield should raise on Use with an empty main hand")
        val initial = player.health
        strike(32.5f, true)
        h.assertTrue(player.health == initial && BallisticShield.remaining(stack.copy()) == 127.5f,
            "A frontal hit must subtract its exact damage (health=${player.health}, charge=${BallisticShield.remaining(stack)})")
        strike(1f, false)
        h.assertTrue(player.health < initial && BallisticShield.remaining(stack) == 127.5f,
            "An attack from behind must bypass the shield")
        val healthBeforeBreak = player.health
        strike(127.5f, true)
        h.assertTrue(player.offhandItem.isEmpty && !player.isUsingItem && player.health == healthBeforeBreak,
            "Cumulative 160 damage must break the item and absorb the breaking hit")
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "port_test")
    fun pistolAimInterceptsOnlyIncomingFirearmRounds(h: GameTestHelper) {
        val player = equipShield(h, FakePlayer(h.level, GameProfile(UUID.randomUUID(), "BallisticShieldQA")))
        val shield = player.offhandItem
        fun gun(id: String, aim: Boolean) {
            val item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("superbwarfare", id))
            val stack = ItemStack(item)
            GunData.from(stack).zooming.set(aim)
            player.setItemInHand(InteractionHand.MAIN_HAND, stack)
        }
        fun shoot(x: Double = 0.0, incoming: Boolean = true): Boolean {
            val face = BallisticShield.face(player)
            val normal = face.normal.scale(if (incoming) 1.0 else -1.0)
            val round = ModEntities.SENTRY_BULLET.get().create(h.level)!!
            round.setPos(face.origin.add(face.right.scale(x)).add(normal.scale(3.0)))
            round.deltaMovement = normal.scale(-6.0)
            round.setDamage(31.25f)
            return ShieldInterception.intercept(round, emptyList(), listOf(player)) && round.isRemoved
        }
        gun("mp_443", false)
        h.assertTrue(!shoot(), "Hip fire leaves the shield folded")
        gun("ak_12", true)
        h.assertTrue(!shoot(), "Rifle aim leaves the shield folded")
        gun("mp_443", true)
        h.assertTrue(!shoot(incoming = false) && !shoot(x = 1.0), "Only incoming rounds on the plate are blocked")
        h.assertTrue(shoot() && BallisticShield.remaining(shield) == 128.75f,
            "Aiming a supported pistol must intercept fast incoming rounds and charge their exact damage")
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "port_test")
    fun backMountProtectsOnlyTheRearAndConsumesTheMountedShield(h: GameTestHelper) {
        val player = equipShield(h, FakePlayer(h.level, GameProfile(UUID.randomUUID(), "BallisticBackQA")))
        val shield = player.offhandItem
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("superbwarfare", "ak_12"))))
        h.assertTrue(BallisticShield.onBack(player) === shield, "Two-handed weapons stow the off-hand shield")
        val face = BallisticShield.rearFace(player)
        fun shoot(damage: Float, incoming: Boolean, x: Double = 0.0): Boolean {
            val normal = face.normal.scale(if (incoming) 1.0 else -1.0)
            val round = ModEntities.SENTRY_BULLET.get().create(h.level)!!
            round.setPos(face.origin.add(face.right.scale(x)).add(normal.scale(3.0)))
            round.deltaMovement = normal.scale(-6.0)
            round.setDamage(damage)
            return ShieldInterception.intercept(round, emptyList(), listOf(player)) && round.isRemoved
        }
        h.assertTrue(!shoot(55f, false) && !shoot(55f, true, .8), "Back protection has a one-sided bounded plate")
        h.assertTrue(shoot(55f, true) && BallisticShield.remaining(shield) == 105f, "Back hits spend the off-hand shield's capacity")
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY)
        player.setItemSlot(EquipmentSlot.CHEST, shield)
        h.assertTrue(shoot(105f, true) && player.getItemBySlot(EquipmentSlot.CHEST).isEmpty,
            "The breaking hit is absorbed and removes the shield from its equipped slot")
        h.succeed()
    }

    @JvmStatic
    @GameTest(template = "port_test")
    fun mainHandWinsWhenBothKindsOfShieldAreHeld(h: GameTestHelper) {
        val player = equipShield(h, FakePlayer(h.level, GameProfile(UUID.randomUUID(), "ShieldHandQA")))
        val ballistic = player.offhandItem
        val directional = ItemStack(ModItems.DIRECTIONAL_SHIELD.get())
        player.setItemInHand(InteractionHand.MAIN_HAND, directional)
        h.assertTrue(BallisticShield.equipped(player) == null && DirectionalShield.equipped(player) === directional,
            "A main-hand directional shield suppresses an off-hand ballistic shield")
        player.setItemInHand(InteractionHand.OFF_HAND, directional)
        player.setItemInHand(InteractionHand.MAIN_HAND, ballistic)
        h.assertTrue(DirectionalShield.equipped(player) == null && BallisticShield.equipped(player) === ballistic,
            "A main-hand ballistic shield suppresses an off-hand directional shield")
        h.succeed()
    }
}
