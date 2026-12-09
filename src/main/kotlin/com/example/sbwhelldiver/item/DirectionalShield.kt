package com.example.sbwhelldiver.item

import com.atsuishio.superbwarfare.data.gun.toGunData
import com.atsuishio.superbwarfare.data.gun.GunType
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.compat.TaczShieldAim
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.component.CustomData
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.InteractionHand
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.ModList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object DirectionalShield {
    const val CAPACITY = 160f
    const val REGEN_PER_TICK = 50f / 20f
    const val HIT_DELAY = 60L
    const val BREAK_DELAY = 120L
    private const val DATA_KEY = "DirectionalShield"
    private const val SKIN = .004
    private const val RADIUS_X = .21625
    private const val RADIUS_Y = .283
    private const val HALF_WIDTH = 2.163
    private const val BEND = .24

    data class Point(val x: Double, val y: Double)

    data class Cell(val center: Point, val corners: List<Point>, val edge: List<Boolean>) {
        fun contains(x: Double, y: Double): Boolean {
            val u = abs(x - center.x) / RADIUS_X
            val v = abs(y - center.y) / RADIUS_Y
            return v <= sqrt(3.0) / 2 && u + v / sqrt(3.0) <= 1.0
        }
    }

    // A shared footprint keeps the visible honeycomb edge and projectile interception aligned.
    val cells: List<Cell> = buildList {
        val rowHeight = sqrt(3.0) * RADIUS_Y
        val centers = buildList {
            for (column in -6..6) {
                for (row in -1..1) {
                    if (abs(column) == 6 && row != 0) continue
                    add(Point(column * RADIUS_X * 1.5, (row + abs(column % 2) * .5) * rowHeight))
                }
            }
        }
        for (center in centers) {
            val corners = List(6) { index ->
                val angle = index * PI / 3
                Point(center.x + cos(angle) * RADIUS_X, center.y + sin(angle) * RADIUS_Y)
            }
            val outer = corners.indices.map { index ->
                val a = corners[index]
                val b = corners[(index + 1) % 6]
                val neighbor = Point(a.x + b.x - center.x, a.y + b.y - center.y)
                centers.none { abs(it.x - neighbor.x) < 1e-6 && abs(it.y - neighbor.y) < 1e-6 }
            }
            add(Cell(center, corners, outer))
        }
    }

    private val halfHeight = cells.maxOf { cell -> cell.corners.maxOf { abs(it.y) } }
    private val curve = BEND / (HALF_WIDTH * HALF_WIDTH)

    data class Surface(val center: Vec3, val forward: Vec3, val right: Vec3, val up: Vec3) {
        fun point(x: Double, y: Double): Vec3 =
            center.add(right.scale(x)).add(up.scale(y)).subtract(forward.scale(curve * x * x))

        fun coordinates(point: Vec3): Point {
            val local = point.subtract(center)
            return Point(local.dot(right), local.dot(up))
        }

        fun contains(point: Vec3): Boolean {
            val local = point.subtract(center)
            val x = local.dot(right)
            return abs(local.dot(forward) + curve * x * x) <= SKIN &&
                withinOutline(x, local.dot(up))
        }

        fun entry(from: Vec3, to: Vec3): Double? {
            val start = from.subtract(center)
            val motion = to.subtract(from)
            val x = start.dot(right)
            val dx = motion.dot(right)
            val a = curve * dx * dx
            val b = motion.dot(forward) + 2 * curve * x * dx
            val c = start.dot(forward) + curve * x * x
            if (c < -1e-7 || b >= -1e-8) return null
            val discriminant = b * b - 4 * a * c.coerceAtLeast(0.0)
            if (discriminant <= 0.0) return null
            // The first crossing is inward. The rational form is stable for nearly straight shots.
            val t = 2 * c.coerceAtLeast(0.0) / (-b + sqrt(discriminant))
            if (t > 1.0 || !withinOutline(x + dx * t, start.dot(up) + motion.dot(up) * t)) return null
            return t
        }
    }

    private fun withinOutline(x: Double, y: Double): Boolean =
        abs(x) <= HALF_WIDTH + .05 && abs(y) <= halfHeight && cells.any { it.contains(x, y) }

    fun surface(player: Player, partial: Float = 1f): Surface {
        val yaw = Mth.rotLerp(partial, player.yRotO, player.yRot)
        val pitch = Mth.lerp(partial, player.xRotO, player.xRot)
        val forward = Vec3.directionFromRotation(pitch, yaw)
        val right = Vec3.directionFromRotation(0f, yaw - 90)
        val up = forward.cross(right)
        val center = player.getPosition(partial).add(0.0, player.bbHeight * .73, 0.0)
            .add(Vec3.directionFromRotation(0f, yaw).scale(1.12))
        return Surface(center, forward, right, up)
    }

    data class Charge(val healthAtHit: Float, val rechargeAt: Long, val impact: Point) {
        val lastHit get() = rechargeAt - if (healthAtHit == 0f) BREAK_DELAY else HIT_DELAY

        fun health(now: Long): Float =
            (healthAtHit + (now - rechargeAt).coerceIn(0L, 64L) * REGEN_PER_TICK).coerceAtMost(CAPACITY)
    }

    private val charged = Charge(CAPACITY, 0L, Point(0.0, 0.0))

    fun charge(stack: ItemStack): Charge {
        val root = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return charged
        if (!root.contains(DATA_KEY, 10)) return charged
        val data = root.getCompound(DATA_KEY)
        val health = data.getFloat("Health").takeIf(Float::isFinite)?.coerceIn(0f, CAPACITY) ?: CAPACITY
        return Charge(health, data.getLong("RechargeAt"), Point(data.getDouble("X"), data.getDouble("Y")))
    }

    fun hand(player: Player): InteractionHand? =
        HandheldShields.hand(player)?.takeIf { player.getItemInHand(it).item is DirectionalShieldItem }

    fun equipped(player: Player): ItemStack? = hand(player)?.let(player::getItemInHand)

    internal fun isGun(stack: ItemStack): Boolean = stack.item is GunItem ||
        (ModList.get().isLoaded("tacz") && TaczShieldAim.isGun(stack))

    fun holdingGun(player: Player): Boolean = isGun(player.mainHandItem) || isGun(player.offhandItem)

    fun canUseByHand(player: Player, hand: InteractionHand): Boolean =
        !player.isPassenger && hand(player) == hand && !holdingGun(player)

    fun usingByHand(player: Player): Boolean =
        player.isUsingItem && player.useItem.item is DirectionalShieldItem &&
            canUseByHand(player, player.usedItemHand)

    fun canAim(player: Player): Boolean {
        if (player.isPassenger || hand(player) != InteractionHand.OFF_HAND) return false
        return isSupportedGun(player.mainHandItem)
    }

    internal fun isSupportedGun(stack: ItemStack): Boolean {
        if (stack.item !is GunItem) return ModList.get().isLoaded("tacz") && TaczShieldAim.isSupportedGun(stack)
        val type = requireNotNull(stack.toGunData()).getDefault().gunType
        return type == GunType.HANDGUN || type == GunType.SMG
    }

    private fun aiming(player: Player): Boolean {
        if (!canAim(player)) return false
        return !gunReloading(player) && gunAiming(player)
    }

    internal fun gunReloading(player: Player): Boolean {
        val stack = player.mainHandItem
        return if (stack.item is GunItem) requireNotNull(stack.toGunData()).reloading()
        else ModList.get().isLoaded("tacz") && TaczShieldAim.reloading(player)
    }

    internal fun gunAiming(player: Player): Boolean {
        val stack = player.mainHandItem
        return if (stack.item is GunItem) requireNotNull(stack.toGunData()).zooming.get() else TaczShieldAim.aiming(player)
    }

    fun raised(player: Player): Boolean = usingByHand(player) || aiming(player)

    fun active(player: Player): Boolean {
        val stack = equipped(player) ?: return false
        return raised(player) && charge(stack).health(player.level().gameTime) > 0f
    }

    fun absorb(player: Player, damage: Float, point: Vec3): Boolean {
        if (damage.isNaN() || damage < 0f || !raised(player)) return false
        val stack = equipped(player) ?: return false
        val now = player.level().gameTime
        val current = charge(stack).health(now)
        if (current <= 0f) return false
        if (damage == 0f) return true
        val health = (current - damage).coerceAtLeast(0f)
        val position = surface(player).coordinates(point)
        val record = CompoundTag()
        record.putFloat("Health", health)
        record.putLong("RechargeAt", now + if (health == 0f) BREAK_DELAY else HIT_DELAY)
        record.putDouble("X", position.x)
        record.putDouble("Y", position.y)
        CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.put(DATA_KEY, record) }
        return true
    }
}
