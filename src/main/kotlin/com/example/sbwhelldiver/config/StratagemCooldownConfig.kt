package com.example.sbwhelldiver.config

import net.minecraftforge.common.ForgeConfigSpec
import kotlin.math.roundToInt

/** Native StratagemSettings base values, with Synthetic Supplementation and Morale Augmentation. */
object StratagemCooldownConfig {
    val baseSeconds = linkedMapOf(
        "machine_deployment_beacon" to 0.0,
        "resupply" to 0.0,
        "hellbomb" to 0.0,
        "fast_recon_vehicle" to 480.0,
        "frv_supply" to 480.0,
        "frv_flamer" to 480.0,
        "bastion" to 480.0,
        "storm" to 480.0,
        "patriot" to 600.0,
        "emancipator" to 600.0,
        "mini_missile_silo" to 180.0,
        "hellbomb_backpack" to 300.0,
        "c4_backpack" to 480.0,
        "supply_backpack" to 480.0,
        "jump_pack" to 480.0,
        "hover_pack" to 480.0,
        "warp_pack" to 480.0,
        "shield_pack" to 480.0,
        "directional_shield" to 300.0,
        "ballistic_shield" to 300.0,
        "guard_dog" to 480.0,
        "laser_guard_dog" to 480.0,
        "stun_guard_dog" to 480.0,
        "flame_guard_dog" to 480.0,
        "gas_guard_dog" to 480.0,
        "orbital_120mm_he_barrage" to 180.0, "orbital_380mm_he_barrage" to 240.0, "orbital_walking_barrage" to 240.0,
        "orbital_gas_strike" to 75.0,
        "orbital_ems_strike" to 75.0,
        "orbital_smoke_strike" to 75.0,
        "orbital_napalm_barrage" to 240.0,
        "orbital_airburst_strike" to 100.0,
        "orbital_gatling_barrage" to 70.0,
        "orbital_precision_strike" to 80.0,
        "orbital_railcannon_strike" to 210.0,
        "orbital_laser" to 300.0,
        "machine_gun_sentry" to 90.0, "gatling_sentry" to 150.0,
        "rocket_sentry" to 150.0, "autocannon_sentry" to 150.0,
        "mortar_sentry" to 180.0, "gas_mortar_sentry" to 180.0, "ems_mortar_sentry" to 180.0,
        "flame_sentry" to 100.0, "laser_sentry" to 150.0, "tesla_tower" to 120.0,
        "hmg_emplacement" to 180.0, "anti_tank_emplacement" to 180.0,
        "grenadier_battlement" to 120.0, "shield_generator" to 90.0,
        "anti_personnel_minefield" to 120.0, "anti_tank_minefield" to 120.0,
        "incendiary_minefield" to 120.0, "gas_minefield" to 120.0,
        "eagle_airstrike" to 15.0, "eagle_strafing_run" to 15.0,
        "eagle_cluster_bomb" to 15.0, "eagle_110mm_rocket_pods" to 15.0, "eagle_500kg_bomb" to 15.0, "eagle_smoke_strike" to 15.0, "eagle_gas_strike" to 15.0, "eagle_napalm_airstrike" to 15.0,
    )
    internal val cooldowns = linkedMapOf<String, ForgeConfigSpec.DoubleValue>()
    internal val uses = linkedMapOf<String, ForgeConfigSpec.IntValue>()
    internal lateinit var autoRearm: ForgeConfigSpec.DoubleValue
    internal lateinit var manualRearm: ForgeConfigSpec.DoubleValue
    fun register(builder: ForgeConfigSpec.Builder) {
        builder.comment("战备冷却（秒），默认采用满舰船升级。Cooldowns in seconds, fully upgraded defaults.").push("stratagems")
        for ((id, base) in baseSeconds) {
            builder.push(id)
            cooldowns[id] = builder.comment("抵达后开始冷却；飞鹰之间共享周转，采用刚使用战备的冷却时间。",
                "Cooldown starts on arrival; Eagle turnaround is shared. Zero disables the wait.")
                .defineInRange("cooldownSeconds", upgradedSeconds(id, base), 0.0, 86400.0)
            if (id.startsWith("eagle_")) uses[id] = builder.comment("独立使用次数；一次重新武装补满所有飞鹰。Uses per rearm, independent for each Eagle stratagem.")
                .defineInRange("uses", com.example.sbwhelldiver.entity.EagleAttack.fromId(id).defaultUses, 1, 1000)
            if (id == "patriot" || id == "emancipator") uses[id] = builder.defineInRange("uses", 2, 1, 1000)
            if(id=="orbital_laser") uses[id]=builder.comment("每位玩家的持久使用次数；关闭冷却可恢复次数。Persistent uses per player; disabling cooldown restores uses.").defineInRange("uses",3,1,1000)
            builder.pop()
        }
        builder.push("eagle_rearm")
        autoRearm = builder.comment("全部次数耗尽时自动补给，满升级 114 秒。Fully upgraded automatic rearm.")
            .defineInRange("automaticSeconds", 114.0, 0.0, 86400.0)
        manualRearm = builder.comment("仍有余弹时手动补给，满升级 102.6 秒。Manual rearm with remaining ordnance.")
            .defineInRange("manualSeconds", 102.6, 0.0, 86400.0)
        builder.pop(2)
    }
    fun upgradedSeconds(id: String, base: Double) = base * if (id == "mini_missile_silo") 1.0 else if (id.startsWith("eagle_")) .5 * .95 else .9 * .95
    fun ticks(id: String) = (cooldowns.getValue(id).get() * 20).roundToInt()
    fun purchasedCapacity(id: String): Int = when (id) {
        "resupply" -> 5
        "hellbomb" -> 1
        else -> 0
    }

    fun hasPurchasedUses(id: String) = purchasedCapacity(id) > 0

    fun maxUses(id: String) = if (hasPurchasedUses(id)) purchasedCapacity(id) else uses[id]?.get() ?: -1
    fun rearmTicks(hasOrdnance: Boolean) = ((if (hasOrdnance) manualRearm else autoRearm).get() * 20).roundToInt()
}
