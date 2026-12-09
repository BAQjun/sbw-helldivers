package com.example.sbwhelldiver.item

import com.atsuishio.superbwarfare.data.gun.GunData
import com.example.sbwhelldiver.entity.C4Audio
import com.example.sbwhelldiver.entity.C4ChargeEntity
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.network.C4ActionPacket
import com.example.sbwhelldiver.network.C4RackStatePacket
import com.example.sbwhelldiver.network.C4StatePacket
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.EntityJoinLevelEvent
import net.minecraftforge.event.entity.EntityLeaveLevelEvent
import net.minecraftforge.event.entity.living.LivingSwapItemsEvent
import net.minecraftforge.event.entity.player.PlayerEvent
import net.minecraftforge.event.TickEvent
import java.util.UUID
import java.util.WeakHashMap
import com.google.common.collect.MapMaker

/** Virtual hand selection never writes a gun to the player's inventory. */
object C4Loadout {
    enum class Action(val ticks: Int) { DRAW(8), THROW(8), RELOAD(10), DETONATE(8), STOW(8), RECOVER(10), THROW_HOLD(4) }
    private class Session(val pack: ItemStack, val slot: Int, val remote: ItemStack, var chamber: Int,
                          var action: Action?, var started: Long) {
        var throwTicks = Action.THROW.ticks
        var recoverTicks = Action.RECOVER.ticks
        var reloadTicks = Action.RELOAD.ticks
        var syncedRackCount = C4RackStatePacket.FROM_STACK

        fun duration(action: Action) = when (action) {
            Action.THROW -> throwTicks
            Action.RECOVER -> recoverTicks
            Action.RELOAD -> reloadTicks
            else -> action.ticks
        }
    }
    private class ClientSelection(val remote: ItemStack, var state: C4StatePacket)
    private val sessions = MapMaker().weakKeys().makeMap<ServerPlayer, Session>()
    private val clientSelections = MapMaker().weakKeys().makeMap<Player, ClientSelection>()
    private val trackedRacks = WeakHashMap<Player, Int>()
    private val charges = WeakHashMap<MinecraftServer, MutableMap<UUID, MutableSet<C4ChargeEntity>>>()

    fun register() {
        MinecraftForge.EVENT_BUS.addListener(::tick)
        MinecraftForge.EVENT_BUS.addListener(::join)
        MinecraftForge.EVENT_BUS.addListener(::leave)
        MinecraftForge.EVENT_BUS.addListener(::startTracking)
        MinecraftForge.EVENT_BUS.addListener<LivingSwapItemsEvent.Hands> { event ->
            val player = event.entity as? Player ?: return@addListener
            if (selected(player) != null) event.isCanceled = true
        }
    }

    private fun valid(player: ServerPlayer, session: Session) =
        player.isAlive && !player.isSpectator && !player.isPassenger && player.inventory.selected == session.slot &&
            player.containerMenu === player.inventoryMenu && StratagemBackpacks.equipped(player) === session.pack

    fun selected(player: Player): ItemStack? = when (player) {
        is ServerPlayer -> sessions[player]?.takeIf { valid(player, it) }?.remote
        else -> selectedClient(player)?.remote
    }

    private fun selectedClient(player: Player) = clientSelections[player]?.takeIf {
        player.inventory.selected == it.state.slot && player.isAlive && !player.isPassenger
    }

    internal fun clientChamber(player: Player): Int? = selectedClient(player)?.state?.chamber

    internal fun updateClient(player: Player, state: C4StatePacket) {
        if (state.slot !in 0..8) {
            clientSelections.remove(player)
            return
        }
        val selection = clientSelections[player]?.takeIf { it.state.slot == state.slot }
            ?: ClientSelection(ItemStack(ModItems.C4_REMOTE.get()), state)
                .also { clientSelections[player] = it }
        selection.state = state
        C4Remote.setAmmo(GunData.from(selection.remote), state.chamber, state.reserve)
    }

    internal fun updateRackCount(player: Player, count: Int) {
        if (count in 0..C4Backpack.CAPACITY) trackedRacks[player] = count else trackedRacks.remove(player)
    }

    internal fun rackCount(player: Player, pack: ItemStack): Int {
        val selection = clientSelections[player]
        if (selection != null && selectedClient(player) === selection) return selection.state.reserve
        return (if (selection == null) trackedRacks[player] else null) ?: C4Backpack.charges(pack)
    }

    private fun startTracking(event: PlayerEvent.StartTracking) {
        val viewer = event.entity as? ServerPlayer ?: return
        val player = event.target as? ServerPlayer ?: return
        val session = sessions[player] ?: return
        if (valid(player, session)) C4RackStatePacket(player.id, session.syncedRackCount).sendTo(viewer)
    }

    fun deselect(player: Player) {
        if (player is ServerPlayer) {
            sessions.remove(player) ?: return
            C4StatePacket(-1, 0, 0, -1).send(player)
            C4RackStatePacket(player.id, C4RackStatePacket.FROM_STACK).broadcast(player)
        } else clientSelections.remove(player)
    }

    internal fun toggle(player: ServerPlayer, pack: ItemStack) {
        if (player.isPassenger || player.containerMenu !== player.inventoryMenu) return
        val previous = sessions[player]
        if (previous != null && valid(player, previous)) {
            if (previous.action != Action.STOW) begin(player, previous, Action.STOW)
            return
        }
        BeaconQuickSlot.deselect(player)
        player.stopUsingItem()
        val session = Session(pack, player.inventory.selected, ItemStack(ModItems.C4_REMOTE.get()),
            if (C4Backpack.charges(pack) > 0) 1 else 0, null, player.level().gameTime)
        sessions[player] = session
        begin(player, session, Action.DRAW)
    }

    internal fun action(player: ServerPlayer, request: C4ActionPacket) {
        val state = sessions[player]?.takeIf { valid(player, it) } ?: return
        if (state.action != null) return
        if (request.detonate) {
            begin(player, state, Action.DETONATE)
            charges[player.server]?.get(player.uuid)?.toList()?.forEach { it.detonate(player) }
        } else if (state.chamber == 1 && C4Backpack.charges(state.pack) > 0) {
            state.throwTicks = request.throwTicks.coerceIn(1, Action.THROW.ticks)
            state.recoverTicks = request.recoverTicks.coerceIn(1, Action.RECOVER.ticks)
            state.reloadTicks = request.reloadTicks.coerceIn(1, Action.RELOAD.ticks)
            begin(player, state, Action.THROW)
        }
    }

    private fun begin(player: ServerPlayer, session: Session, next: Action) {
        session.action = next
        session.started = player.level().gameTime
        sync(player, session, next)
        val cue = when (next) {
            Action.DRAW -> C4Audio.Cue.DRAW
            Action.STOW -> C4Audio.Cue.STOW
            Action.RELOAD -> C4Audio.Cue.RELOAD
            Action.DETONATE -> C4Audio.Cue.TRIGGER
            Action.THROW, Action.THROW_HOLD, Action.RECOVER -> return
        }
        C4Audio.play(player.serverLevel(), player.position(), cue)
    }

    internal fun restock(player: ServerPlayer, pack: ItemStack) {
        if (C4Backpack.charges(pack) == C4Backpack.CAPACITY) return
        C4Backpack.setCharges(pack, C4Backpack.CAPACITY)
        val session = sessions[player]?.takeIf { it.pack === pack && valid(player, it) } ?: return
        if (session.chamber == 0 && session.action == null) begin(player, session, Action.RELOAD)
        else sync(player, session, session.action, ammoOnly = true)
    }

    private fun sync(player: ServerPlayer, session: Session, action: Action?, ammoOnly: Boolean = false) {
        val reserve = (C4Backpack.charges(session.pack) - session.chamber).coerceAtLeast(0)
        C4Remote.setAmmo(GunData.from(session.remote), session.chamber, reserve)
        val duration = action?.let(session::duration) ?: 0
        val animation = if (ammoOnly) C4StatePacket.AMMO_ONLY else action?.ordinal ?: -1
        C4StatePacket(session.slot, session.chamber, reserve, animation, duration).send(player)
        if (reserve != session.syncedRackCount) {
            session.syncedRackCount = reserve
            C4RackStatePacket(player.id, reserve).broadcast(player)
        }
    }

    private fun tick(event: TickEvent.PlayerTickEvent) {
        if (event.phase != TickEvent.Phase.START) return
        val player = event.player as? ServerPlayer ?: return
        val session = sessions[player] ?: return
        if (!valid(player, session)) {
            deselect(player)
            return
        }
        val action = session.action ?: return
        val elapsed = player.level().gameTime - session.started
        val duration = session.duration(action)
        if (action == Action.RELOAD && session.chamber == 0 && elapsed * 5 >= duration * 3 &&
            C4Backpack.charges(session.pack) > 0) {
            session.chamber = 1
            if (elapsed < duration) sync(player, session, action, ammoOnly = true)
        }
        if (elapsed < duration) return
        session.action = null
        when (action) {
            Action.STOW -> deselect(player)
            Action.THROW -> {
                if (launch(player, session.pack)) {
                    session.chamber = 0
                    begin(player, session, Action.THROW_HOLD)
                } else sync(player, session, null)
            }
            Action.THROW_HOLD -> begin(player, session, Action.RECOVER)
            Action.RECOVER -> {
                if (C4Backpack.charges(session.pack) > 0) begin(player, session, Action.RELOAD)
                else sync(player, session, null)
            }
            Action.RELOAD -> sync(player, session, null)
            Action.DRAW, Action.DETONATE -> {
                if (session.chamber == 0 && C4Backpack.charges(session.pack) > 0) begin(player, session, Action.RELOAD)
            }
        }
    }

    private fun launch(player: ServerPlayer, backpack: ItemStack): Boolean {
        val remaining = C4Backpack.charges(backpack)
        if (remaining <= 0) return false
        val level = player.serverLevel()
        val charge = ModEntities.C4_CHARGE.get().create(level) ?: return false
        val aim = player.lookAngle
        val side = player.getViewVector(1f).cross(Vec3(0.0, 1.0, 0.0)).normalize()
        val eyes = player.eyePosition
        val hand = eyes.add(side.scale(-.27)).add(0.0, -.21, 0.0).add(aim.scale(.28))
        val clear = level.clip(ClipContext(eyes, hand, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
        charge.setPos(if (clear.type == HitResult.Type.MISS) hand else eyes)
        charge.ownerId = player.uuid
        charge.deltaMovement = aim.scale(1.18).add(0.0, .19, 0.0)
        if (!level.addFreshEntity(charge)) return false
        C4Backpack.setCharges(backpack, remaining - 1)
        C4Audio.play(level, charge.position(), C4Audio.Cue.THROW)
        return true
    }

    private fun join(event: EntityJoinLevelEvent) {
        val charge = event.entity as? C4ChargeEntity ?: return
        val level = event.level as? ServerLevel ?: return
        val owner = charge.ownerId ?: return
        charges.getOrPut(level.server, ::mutableMapOf).getOrPut(owner, ::mutableSetOf).add(charge)
    }

    private fun leave(event: EntityLeaveLevelEvent) {
        val charge = event.entity as? C4ChargeEntity ?: return
        val level = event.level as? ServerLevel ?: return
        val owner = charge.ownerId ?: return
        val byOwner = charges[level.server] ?: return
        val all = byOwner[owner] ?: return
        all.remove(charge)
        if (all.isEmpty()) byOwner.remove(owner)
        if (byOwner.isEmpty()) charges.remove(level.server)
    }
}
