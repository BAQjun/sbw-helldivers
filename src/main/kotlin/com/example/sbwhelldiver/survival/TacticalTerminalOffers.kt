package com.example.sbwhelldiver.survival

/** Sample costs are per purchase, including repeat purchases of a stratagem. */
data class SampleCost(val common:Int, val rare:Int=0, val superSample:Int=0)
enum class TerminalCategory { BASIC, ORBITAL, EAGLE, SENTRY, DEFENSE, VEHICLE, BACKPACK }
data class TerminalOffer(val id:String, val category:TerminalCategory, val cost:SampleCost)
data class DestroyerRefill(val id:String,val minutes:Int,val cost:SampleCost,val limit:Int)

object TacticalTerminalOffers {
    val destroyerCall = SampleCost(50, 15)
    val refills=listOf(DestroyerRefill("destroyer_call",5,destroyerCall,5),DestroyerRefill("destroyer_call_20",20,SampleCost(200,60,1),3),DestroyerRefill("destroyer_call_40",40,SampleCost(400,120,5),1))
    val refillsById=refills.associateBy{it.id}
    private fun offer(category:TerminalCategory, id:String, common:Int, rare:Int=0, superSample:Int=0) =
        TerminalOffer(id, category, SampleCost(common, rare, superSample))
    fun ids(category:TerminalCategory)=if(category==TerminalCategory.BASIC)refills.map{it.id}+all.filter{it.category==category}.map{it.id} else all.filter{it.category==category}.map{it.id}
    val all = listOf(
        offer(TerminalCategory.BASIC,"resupply",150,50,1),
        offer(TerminalCategory.BASIC, "hellbomb", 300, 80, 5),
        offer(TerminalCategory.DEFENSE, "mini_missile_silo", 150, 35, 2),
        offer(TerminalCategory.ORBITAL,"orbital_precision_strike",50,15),
        offer(TerminalCategory.ORBITAL,"orbital_smoke_strike",65,15),
        offer(TerminalCategory.ORBITAL,"orbital_ems_strike",65,15),
        offer(TerminalCategory.ORBITAL,"orbital_gas_strike",75,15),
        offer(TerminalCategory.ORBITAL,"orbital_gatling_barrage",75,15),
        offer(TerminalCategory.ORBITAL,"orbital_airburst_strike",90,15),
        offer(TerminalCategory.ORBITAL,"orbital_120mm_he_barrage",125,18,5),
        offer(TerminalCategory.ORBITAL,"orbital_railcannon_strike",110,15,5),
        offer(TerminalCategory.ORBITAL,"orbital_380mm_he_barrage",150,20,5),
        offer(TerminalCategory.ORBITAL,"orbital_walking_barrage",150,20,5),
        offer(TerminalCategory.ORBITAL,"orbital_napalm_barrage",160,22,5),
        offer(TerminalCategory.ORBITAL,"orbital_laser",180,25,5),
        offer(TerminalCategory.EAGLE,"eagle_strafing_run",50,15),
        offer(TerminalCategory.EAGLE,"eagle_smoke_strike",50,15),
        offer(TerminalCategory.EAGLE,"eagle_airstrike",80,15),
        offer(TerminalCategory.EAGLE,"eagle_cluster_bomb",80,15),
        offer(TerminalCategory.EAGLE,"eagle_napalm_airstrike",110,15,5),
        offer(TerminalCategory.EAGLE,"eagle_gas_strike",110,15,5),
        offer(TerminalCategory.EAGLE,"eagle_110mm_rocket_pods",90,15),
        offer(TerminalCategory.EAGLE,"eagle_500kg_bomb",150,20,5),
        offer(TerminalCategory.SENTRY,"machine_gun_sentry",50,15),
        offer(TerminalCategory.SENTRY,"gatling_sentry",75,15),
        offer(TerminalCategory.SENTRY,"mortar_sentry",75,15),
        offer(TerminalCategory.SENTRY,"flame_sentry",150,20,5),
        offer(TerminalCategory.SENTRY,"gas_mortar_sentry",90,15),
        offer(TerminalCategory.SENTRY,"ems_mortar_sentry",100,15),
        offer(TerminalCategory.SENTRY,"tesla_tower",100,15),
        offer(TerminalCategory.SENTRY,"rocket_sentry",150,20,5),
        offer(TerminalCategory.SENTRY,"autocannon_sentry",150,20,5),
        offer(TerminalCategory.SENTRY,"laser_sentry",90,15),
        offer(TerminalCategory.DEFENSE,"anti_personnel_minefield",50,15),
        offer(TerminalCategory.DEFENSE,"incendiary_minefield",70,15),
        offer(TerminalCategory.DEFENSE,"gas_minefield",70,15),
        offer(TerminalCategory.DEFENSE,"hmg_emplacement",110,15,5),
        offer(TerminalCategory.DEFENSE,"shield_generator",75,15),
        offer(TerminalCategory.DEFENSE,"anti_tank_minefield",70,15),
        offer(TerminalCategory.DEFENSE,"anti_tank_emplacement",150,20,5),
        offer(TerminalCategory.DEFENSE,"grenadier_battlement",110,15,5),
        offer(TerminalCategory.BACKPACK, "supply_backpack", 260, 70, 10),
        offer(TerminalCategory.BACKPACK, "c4_backpack", 250, 60, 5),
        offer(TerminalCategory.BACKPACK, "hellbomb_backpack", 330, 90, 6),
        offer(TerminalCategory.BACKPACK, "jump_pack", 180, 40, 5),
        offer(TerminalCategory.BACKPACK, "hover_pack", 200, 45, 5),
        offer(TerminalCategory.BACKPACK, "warp_pack", 300, 90, 10),
        offer(TerminalCategory.BACKPACK, "shield_pack", 200, 45, 5),
        offer(TerminalCategory.BACKPACK,"directional_shield",180,40,5),
        offer(TerminalCategory.BACKPACK,"ballistic_shield",90,20),
        offer(TerminalCategory.BACKPACK, "guard_dog", 180, 40, 5),
        offer(TerminalCategory.BACKPACK, "laser_guard_dog", 260, 70, 10),
        offer(TerminalCategory.BACKPACK, "stun_guard_dog", 280, 80, 10),
        offer(TerminalCategory.BACKPACK, "flame_guard_dog", 240, 60, 5),
        offer(TerminalCategory.BACKPACK, "gas_guard_dog", 220, 50, 5),
        offer(TerminalCategory.VEHICLE, "fast_recon_vehicle", 250, 75, 3),
        offer(TerminalCategory.VEHICLE, "frv_supply", 250, 75, 3),
        offer(TerminalCategory.VEHICLE, "frv_flamer", 250, 75, 3),
        offer(TerminalCategory.VEHICLE, "bastion", 350, 95, 6),
        offer(TerminalCategory.VEHICLE, "storm", 350, 95, 6),
        offer(TerminalCategory.VEHICLE, "patriot", 450, 130, 12),
        offer(TerminalCategory.VEHICLE, "emancipator", 450, 130, 12),
    ).sortedWith(compareBy({ it.cost.superSample }, { it.cost.rare }, { it.cost.common }))
    val byId = all.associateBy { it.id }
}

/** Visual easing only; purchase authorization must still use the full server-side duration. */
object TacticalTerminalHold {
    // Original shop recording: hold starts at 7.550 s, completion at 8.873 s.
    const val DURATION_TICKS = 27L
    // A slow server can take much longer than real time to advance its ticks.
    fun serverDurationReached(ticks:Long,elapsedNanos:Long) =
        ticks >= DURATION_TICKS || elapsedNanos >= DURATION_TICKS * 50_000_000L
    fun maskProgress(elapsedTicks:Double):Double {
        val t = (elapsedTicks / DURATION_TICKS).coerceIn(0.0, 1.0)
        return 1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t)
    }
}
