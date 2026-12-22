package com.example.sbwhelldiver.stratagem

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.StratagemItem
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import java.util.UUID

enum class StratagemCategory(val beamColor: Int) {
    GREEN(0x27BAFF), BLUE(0x27BAFF), RED(0xFF3434)
}

data class StratagemDefinition(val id: String, val code: List<Int>, val category: StratagemCategory = StratagemCategory.GREEN) {
    val dropId get() = ResourceLocation.fromNamespaceAndPath(MOD_ID, id)
    val itemId get() = ResourceLocation.fromNamespaceAndPath(MOD_ID, "${id}_stratagem")
    val translation get() = "item.$MOD_ID.${id}_stratagem"
    val icon get() = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/item/${id}_stratagem.png")
}

/** Direction order and codes taken from the installed game's StratagemSettings. */
object Stratagems {
    fun dimensionAllowed(dimension: String) = dimension != "minecraft:the_nether"
    const val UP = 0
    const val RIGHT = 1
    const val DOWN = 2
    const val LEFT = 3
    val definitions = listOf(
        StratagemDefinition("fast_recon_vehicle", listOf(LEFT, DOWN, RIGHT, DOWN, RIGHT, DOWN, UP), StratagemCategory.BLUE),
        StratagemDefinition("frv_supply", listOf(LEFT, DOWN, LEFT, LEFT, DOWN, UP, RIGHT), StratagemCategory.BLUE),
        StratagemDefinition("frv_flamer", listOf(LEFT, DOWN, RIGHT, UP, DOWN, RIGHT, LEFT), StratagemCategory.BLUE),
        StratagemDefinition("bastion", listOf(LEFT, DOWN, RIGHT, DOWN, LEFT, DOWN, UP, DOWN), StratagemCategory.BLUE),
        StratagemDefinition("storm", listOf(LEFT, DOWN, RIGHT, DOWN, LEFT, DOWN, UP, LEFT, RIGHT), StratagemCategory.BLUE),
        StratagemDefinition("patriot", listOf(LEFT, DOWN, RIGHT, UP, LEFT, DOWN, DOWN), StratagemCategory.BLUE),
        StratagemDefinition("emancipator", listOf(LEFT, DOWN, RIGHT, UP, LEFT, DOWN, UP), StratagemCategory.BLUE),
        StratagemDefinition("mini_missile_silo", listOf(DOWN, UP, RIGHT, DOWN, DOWN), StratagemCategory.BLUE),
        StratagemDefinition("orbital_gas_strike",listOf(RIGHT,RIGHT,DOWN,RIGHT),StratagemCategory.RED),
        StratagemDefinition("orbital_ems_strike",listOf(RIGHT,RIGHT,LEFT,DOWN),StratagemCategory.RED),
        StratagemDefinition("orbital_smoke_strike",listOf(RIGHT,RIGHT,DOWN,UP),StratagemCategory.RED),
        StratagemDefinition("orbital_napalm_barrage",listOf(RIGHT,RIGHT,DOWN,LEFT,RIGHT,UP),StratagemCategory.RED),
        StratagemDefinition("orbital_laser",listOf(RIGHT,DOWN,UP,RIGHT,DOWN),StratagemCategory.RED),
        StratagemDefinition("orbital_120mm_he_barrage",listOf(RIGHT,RIGHT,DOWN,LEFT,RIGHT,DOWN),StratagemCategory.RED),
        StratagemDefinition("orbital_380mm_he_barrage",listOf(RIGHT,DOWN,UP,UP,LEFT,DOWN,DOWN),StratagemCategory.RED),
        StratagemDefinition("orbital_walking_barrage",listOf(RIGHT,DOWN,RIGHT,DOWN,RIGHT,DOWN),StratagemCategory.RED),
        StratagemDefinition("orbital_airburst_strike",listOf(RIGHT,RIGHT,RIGHT),StratagemCategory.RED),
        StratagemDefinition("orbital_gatling_barrage",listOf(RIGHT,DOWN,LEFT,UP,UP),StratagemCategory.RED),
        StratagemDefinition("orbital_railcannon_strike",listOf(RIGHT,UP,DOWN,DOWN,RIGHT),StratagemCategory.RED),
        StratagemDefinition("orbital_precision_strike",listOf(RIGHT,RIGHT,UP),StratagemCategory.RED),
        StratagemDefinition("eagle_smoke_strike",listOf(0,1,0,2),StratagemCategory.RED),
        StratagemDefinition("eagle_gas_strike",listOf(0,1,3,1),StratagemCategory.RED),
        StratagemDefinition("eagle_napalm_airstrike",listOf(0,1,2,0),StratagemCategory.RED),
        StratagemDefinition("eagle_cluster_bomb",listOf(0,1,2,2,1),StratagemCategory.RED),
        StratagemDefinition("eagle_110mm_rocket_pods",listOf(0,1,0,3),StratagemCategory.RED),
        StratagemDefinition("eagle_500kg_bomb",listOf(0,1,2,2,2),StratagemCategory.RED),
        StratagemDefinition("eagle_airstrike",listOf(UP,RIGHT,DOWN,RIGHT),StratagemCategory.RED),
        StratagemDefinition("eagle_strafing_run",listOf(UP,RIGHT,RIGHT),StratagemCategory.RED),
        StratagemDefinition("stun_guard_dog", listOf(DOWN, UP, LEFT, UP, RIGHT, LEFT), StratagemCategory.BLUE),
        StratagemDefinition("gas_guard_dog", listOf(DOWN, UP, LEFT, UP, RIGHT, UP), StratagemCategory.BLUE),
        StratagemDefinition("flame_guard_dog", listOf(DOWN, UP, LEFT, UP, LEFT, LEFT), StratagemCategory.BLUE),
        StratagemDefinition("laser_guard_dog", listOf(DOWN, UP, LEFT, UP, RIGHT, RIGHT), StratagemCategory.BLUE),
        StratagemDefinition("supply_backpack", listOf(DOWN, LEFT, DOWN, UP, UP, DOWN), StratagemCategory.BLUE),
        StratagemDefinition("c4_backpack", listOf(DOWN, RIGHT, UP, UP, RIGHT, UP), StratagemCategory.BLUE),
        StratagemDefinition("hellbomb_backpack", listOf(DOWN, RIGHT, UP, UP, UP), StratagemCategory.BLUE),
        StratagemDefinition("jump_pack", listOf(DOWN, UP, UP, DOWN, UP), StratagemCategory.BLUE),
        StratagemDefinition("hover_pack", listOf(DOWN, UP, UP, DOWN, LEFT, RIGHT), StratagemCategory.BLUE),
        StratagemDefinition("ballistic_shield", listOf(DOWN, LEFT, DOWN, DOWN, UP, LEFT), StratagemCategory.BLUE),
        StratagemDefinition("directional_shield", listOf(DOWN, UP, LEFT, RIGHT, UP, UP), StratagemCategory.BLUE),
        StratagemDefinition("shield_pack", listOf(DOWN, UP, LEFT, RIGHT, LEFT, RIGHT), StratagemCategory.BLUE),
        StratagemDefinition("warp_pack", listOf(DOWN, LEFT, RIGHT, DOWN, LEFT, RIGHT), StratagemCategory.BLUE),
        StratagemDefinition("guard_dog", listOf(DOWN, UP, LEFT, UP, RIGHT, DOWN), StratagemCategory.BLUE),
        StratagemDefinition("shield_generator",listOf(DOWN,UP,LEFT,RIGHT,LEFT,DOWN)),
        StratagemDefinition("grenadier_battlement",listOf(DOWN,RIGHT,DOWN,LEFT,RIGHT)),
        StratagemDefinition("anti_tank_emplacement",listOf(DOWN,UP,LEFT,RIGHT,RIGHT,RIGHT)),
        StratagemDefinition("hmg_emplacement",listOf(DOWN,UP,LEFT,RIGHT,RIGHT,LEFT)),
        StratagemDefinition("machine_gun_sentry", listOf(DOWN, UP, RIGHT, RIGHT, UP)),
        StratagemDefinition("gatling_sentry", listOf(DOWN, UP, RIGHT, LEFT)),
        StratagemDefinition("rocket_sentry", listOf(DOWN, UP, RIGHT, RIGHT, LEFT)),
        StratagemDefinition("autocannon_sentry", listOf(DOWN, UP, RIGHT, UP, LEFT, UP)),
        StratagemDefinition("mortar_sentry", listOf(DOWN, UP, RIGHT, RIGHT, DOWN)),
        StratagemDefinition("gas_mortar_sentry", listOf(DOWN, UP, RIGHT, DOWN, LEFT)),
        StratagemDefinition("ems_mortar_sentry", listOf(DOWN, DOWN, UP, UP, LEFT)),
        StratagemDefinition("flame_sentry", listOf(DOWN, UP, RIGHT, DOWN, UP, UP)),
        StratagemDefinition("laser_sentry", listOf(DOWN, UP, RIGHT, DOWN, UP, RIGHT)),
        StratagemDefinition("anti_personnel_minefield", listOf(DOWN, LEFT, UP, RIGHT)),
        StratagemDefinition("incendiary_minefield", listOf(DOWN, LEFT, LEFT, DOWN)),
        StratagemDefinition("gas_minefield", listOf(DOWN, LEFT, LEFT, RIGHT)),
        StratagemDefinition("anti_tank_minefield", listOf(DOWN, LEFT, UP, UP)),
        StratagemDefinition("tesla_tower", listOf(DOWN, UP, RIGHT, UP, LEFT, RIGHT)),
    )
    val destroyerCall = StratagemDefinition("call_super_destroyer",listOf(UP,UP,DOWN,DOWN,LEFT,RIGHT,LEFT,RIGHT))
    /** Built into every beacon ball; deliberately excluded from the four card slots. */
    val equipmentDeployment = StratagemDefinition("machine_deployment_beacon", com.example.sbwhelldiver.survival.MachineDeployment.callCode, StratagemCategory.BLUE)
    val resupply = StratagemDefinition("resupply",listOf(DOWN,DOWN,UP,RIGHT),StratagemCategory.BLUE)
    val hellbomb = StratagemDefinition("hellbomb", listOf(DOWN, UP, LEFT, DOWN, UP, RIGHT, DOWN, UP), StratagemCategory.BLUE)
    val destroyerDirection = StratagemDefinition("destroyer_direction",listOf(UP,LEFT,RIGHT,DOWN))
    val destroyerManage = StratagemDefinition("destroyer_manage",listOf(LEFT,RIGHT))
    val destroyerDurations=listOf(
        StratagemDefinition("destroyer_duration_5",listOf(UP)),
        StratagemDefinition("destroyer_duration_20",listOf(LEFT)),
        StratagemDefinition("destroyer_duration_40",listOf(RIGHT)))
    fun isOrbital(id:String)=id.startsWith("orbital_")
    val eagleRearm = StratagemDefinition("eagle_rearm", listOf(UP, UP, LEFT, UP, RIGHT))
    fun commands(loadout: List<StratagemDefinition?>, hasEagles: Boolean = loadout.any { it?.id?.startsWith("eagle_") == true }): List<StratagemDefinition?> =
        listOf(destroyerCall, equipmentDeployment, resupply, hellbomb) + (if (hasEagles) listOf(eagleRearm) + loadout else loadout)
    fun get(id: String) = definitions.firstOrNull { it.id == id } ?: equipmentDeployment.takeIf { it.id == id } ?: resupply.takeIf { it.id == id } ?: hellbomb.takeIf { it.id == id }
    fun fromItem(stack: ItemStack) = (stack.item as? StratagemItem)?.dropEntityId?.path?.let(::get)
    fun matching(loadout: List<StratagemDefinition?>, prefix: List<Int>) = loadout.filterNotNull().filter {
        prefix.size <= it.code.size && it.code.take(prefix.size) == prefix
    }
}

object BeaconData {
    const val LOADOUT = "StratagemLoadout"
    const val SELECTED = "ActivatedStratagem"
    const val ID = "BeaconIdentity"
    private fun data(stack: ItemStack) = stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
        net.minecraft.world.item.component.CustomData.EMPTY).copyTag()
    private fun update(stack: ItemStack, change: (CompoundTag) -> Unit) {
        val tag = data(stack); change(tag)
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag))
    }
    fun hasSelection(stack: ItemStack) = data(stack).contains(SELECTED)
    fun identity(stack: ItemStack): UUID? = data(stack).takeIf { it.hasUUID(ID) }?.getUUID(ID)
    fun ensureIdentity(stack: ItemStack): UUID = identity(stack) ?: UUID.randomUUID().also { id -> update(stack) { it.putUUID(ID, id) } }
    fun storedItems(stack: ItemStack): List<ItemStack> {
        val slots = MutableList(4) { ItemStack.EMPTY }
        for (raw in data(stack).getList(LOADOUT, Tag.TAG_COMPOUND.toInt())) {
            val tag = raw as? CompoundTag ?: continue
            val index = tag.getInt("Slot")
            val id = ResourceLocation.tryParse(tag.getString("id")) ?: continue
            val item = ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id))
            if (index in 0..3 && !item.isEmpty && Stratagems.fromItem(item) != null) slots[index] = item
        }
        return slots
    }
    fun loadout(stack: ItemStack) = storedItems(stack).map(Stratagems::fromItem)
    fun setItems(stack: ItemStack, items: List<ItemStack>) {
        val list = ListTag(); val seen = mutableSetOf<String>()
        for ((index, item) in items.take(4).withIndex()) {
            val def = Stratagems.fromItem(item) ?: continue
            if (!seen.add(def.id)) continue
            list.add(CompoundTag().also {
                it.putInt("Slot", index)
                it.putString("id", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.item).toString())
            })
        }
        update(stack) { it.put(LOADOUT, list); it.remove(SELECTED) }
    }
    fun selected(stack: ItemStack): StratagemDefinition? {
        val id = data(stack).getString(SELECTED)
        if (id == Stratagems.equipmentDeployment.id) return Stratagems.equipmentDeployment
        if (id == Stratagems.resupply.id) return Stratagems.resupply
        if (id == Stratagems.hellbomb.id) return Stratagems.hellbomb
        return loadout(stack).filterNotNull().firstOrNull { it.id == id }
    }
    fun activate(stack: ItemStack, def: StratagemDefinition) = update(stack) { it.putString(SELECTED, def.id) }
    fun clear(stack: ItemStack) = update(stack) { it.remove(SELECTED) }
}
