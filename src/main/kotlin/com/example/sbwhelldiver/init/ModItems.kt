package com.example.sbwhelldiver.init

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.StratagemItem
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item
import net.neoforged.neoforge.registries.DeferredRegister
import net.minecraft.core.registries.BuiltInRegistries
import net.neoforged.neoforge.registries.DeferredHolder

/**
 * 战备物品。
 *
 * 四种炮台战备卡装载于可重复使用的信标球。
 * 它们只在创造模式标签页里给，生存下暂不做合成配方。
 */
object ModItems {

    val ITEMS: DeferredRegister<Item> = DeferredRegister.create(BuiltInRegistries.ITEM, MOD_ID)
    val TACTICAL_TERMINAL=ITEMS.register("tactical_terminal"){_->com.example.sbwhelldiver.survival.TacticalTerminalItem(ModBlocks.TACTICAL_TERMINAL.get(),Item.Properties())}
    val COMMON_SAMPLE=ITEMS.register("common_sample"){_->Item(Item.Properties())}
    val RARE_SAMPLE=ITEMS.register("rare_sample"){_->Item(Item.Properties())}
    val SUPER_SAMPLE=ITEMS.register("super_sample"){_->Item(Item.Properties())}
    val SAMPLE_CONTAINER=ITEMS.register("sample_container"){_->com.example.sbwhelldiver.survival.SampleContainerItem(Item.Properties().stacksTo(1))}
    val STIM_CONTAINER=ITEMS.register("stim_container"){_->com.example.sbwhelldiver.item.StimContainer(Item.Properties().stacksTo(1))}
    val BIOPROCESSOR_CONTAINER=ITEMS.register("bioprocessor_container"){_->com.example.sbwhelldiver.survival.MachineContainerItem(com.example.sbwhelldiver.survival.MachineDeployment.BIOPROCESSOR,Item.Properties().stacksTo(1))}
    val REFINERY_CONTAINER=ITEMS.register("refinery_container"){_->com.example.sbwhelldiver.survival.MachineContainerItem(com.example.sbwhelldiver.survival.MachineDeployment.REFINERY,Item.Properties().stacksTo(1))}

    val ORBITAL_GAS_STRIKE=ITEMS.register("orbital_gas_strike_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_gas_strike"))}
    val ORBITAL_EMS_STRIKE=ITEMS.register("orbital_ems_strike_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_ems_strike"))}
    val ORBITAL_SMOKE_STRIKE=ITEMS.register("orbital_smoke_strike_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_smoke_strike"))}
    val ORBITAL_NAPALM_BARRAGE=ITEMS.register("orbital_napalm_barrage_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_napalm_barrage"))}
    val ORBITAL_LASER=ITEMS.register("orbital_laser_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_laser"))}
    val ORBITAL_120MM_BARRAGE=ITEMS.register("orbital_120mm_he_barrage_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_120mm_he_barrage"))}
    val ORBITAL_380MM_BARRAGE=ITEMS.register("orbital_380mm_he_barrage_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_380mm_he_barrage"))}
    val ORBITAL_WALKING_BARRAGE=ITEMS.register("orbital_walking_barrage_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_walking_barrage"))}
    val ORBITAL_AIRBURST_STRIKE=ITEMS.register("orbital_airburst_strike_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_airburst_strike"))}
    val ORBITAL_GATLING_BARRAGE=ITEMS.register("orbital_gatling_barrage_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_gatling_barrage"))}
    val ORBITAL_RAILCANNON_STRIKE=ITEMS.register("orbital_railcannon_strike_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_railcannon_strike"))}
    val ORBITAL_PRECISION_STRIKE=ITEMS.register("orbital_precision_strike_stratagem"){ _ ->StratagemItem(Item.Properties().stacksTo(16),dropId("orbital_precision_strike"))}
    val EAGLE_CLUSTER_BOMB=ITEMS.register("eagle_cluster_bomb_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_cluster_bomb")) }
    val EAGLE_110MM_ROCKET_PODS=ITEMS.register("eagle_110mm_rocket_pods_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_110mm_rocket_pods")) }
    val EAGLE_500KG_BOMB=ITEMS.register("eagle_500kg_bomb_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_500kg_bomb")) }
    val EAGLE_NAPALM=ITEMS.register("eagle_napalm_airstrike_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_napalm_airstrike")) }
    val EAGLE_GAS=ITEMS.register("eagle_gas_strike_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_gas_strike")) }
    val EAGLE_SMOKE=ITEMS.register("eagle_smoke_strike_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_smoke_strike")) }
    val EAGLE_AIRSTRIKE=ITEMS.register("eagle_airstrike_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_airstrike")) }
    val EAGLE_STRAFING_RUN=ITEMS.register("eagle_strafing_run_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("eagle_strafing_run")) }

    val STUN_GUARD_DOG = ITEMS.register("stun_guard_dog_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16), dropId("stun_guard_dog")) }
    val STUN_GUARD_DOG_BACKPACK = ITEMS.register("stun_guard_dog_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createGuardDog(Item.Properties().stacksTo(1), stun = true)
    }
    val GAS_GUARD_DOG = ITEMS.register("gas_guard_dog_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16), dropId("gas_guard_dog")) }
    val GAS_GUARD_DOG_BACKPACK = ITEMS.register("gas_guard_dog_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createGuardDog(Item.Properties().stacksTo(1), gas = true)
    }
    val FLAME_GUARD_DOG = ITEMS.register("flame_guard_dog_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16), dropId("flame_guard_dog")) }
    val FLAME_GUARD_DOG_BACKPACK = ITEMS.register("flame_guard_dog_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createGuardDog(Item.Properties().stacksTo(1), flame = true)
    }

    val LASER_GUARD_DOG = ITEMS.register("laser_guard_dog_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16), dropId("laser_guard_dog")) }
    val LASER_GUARD_DOG_BACKPACK = ITEMS.register("laser_guard_dog_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createGuardDog(Item.Properties().stacksTo(1), laser = true)
    }

    val JUMP_PACK_STRATAGEM = ITEMS.register("jump_pack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("jump_pack"))
    }
    val JUMP_PACK = ITEMS.register("jump_pack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createJumpPack(Item.Properties().stacksTo(1))
    }
    val HOVER_PACK_STRATAGEM = ITEMS.register("hover_pack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("hover_pack"))
    }
    val HOVER_PACK = ITEMS.register("hover_pack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createHoverPack(Item.Properties().stacksTo(1))
    }
    val WARP_PACK_STRATAGEM = ITEMS.register("warp_pack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("warp_pack"))
    }
    val WARP_PACK = ITEMS.register("warp_pack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createWarpPack(Item.Properties().stacksTo(1))
    }
    val BALLISTIC_SHIELD_STRATAGEM = ITEMS.register("ballistic_shield_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("ballistic_shield"))
    }
    val BALLISTIC_SHIELD = ITEMS.register("ballistic_shield") { _ ->
        com.example.sbwhelldiver.item.BallisticShieldItem(Item.Properties().stacksTo(1))
    }
    val DIRECTIONAL_SHIELD_STRATAGEM = ITEMS.register("directional_shield_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("directional_shield"))
    }
    val DIRECTIONAL_SHIELD = ITEMS.register("directional_shield") { _ ->
        com.example.sbwhelldiver.item.DirectionalShieldItem(Item.Properties().stacksTo(1))
    }
    val SHIELD_PACK_STRATAGEM = ITEMS.register("shield_pack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("shield_pack"))
    }
    val SHIELD_PACK = ITEMS.register("shield_pack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createShieldPack(Item.Properties().stacksTo(1))
    }
    val C4_BACKPACK_STRATAGEM = ITEMS.register("c4_backpack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("c4_backpack"))
    }
    val C4_BACKPACK = ITEMS.register("c4_backpack") { _ -> com.example.sbwhelldiver.item.StratagemBackpacks.createC4(Item.Properties().stacksTo(1)) }
    val C4_REMOTE = ITEMS.register("c4_remote") { _ -> com.example.sbwhelldiver.item.C4Remote(Item.Properties().stacksTo(1)) }

    val FRV_STRATAGEM = ITEMS.register("fast_recon_vehicle_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("fast_recon_vehicle"))
    }
    val FRV_SUPPLY_STRATAGEM = ITEMS.register("frv_supply_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("frv_supply"))
    }
    val FRV_FLAMER_STRATAGEM = ITEMS.register("frv_flamer_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("frv_flamer"))
    }
    val BASTION_STRATAGEM = ITEMS.register("bastion_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("bastion"))
    }
    val STORM_STRATAGEM = ITEMS.register("storm_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("storm"))
    }
    val PATRIOT_STRATAGEM = ITEMS.register("patriot_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("patriot"))
    }
    val EMANCIPATOR_STRATAGEM = ITEMS.register("emancipator_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("emancipator"))
    }
    val SOLO_SILO_STRATAGEM = ITEMS.register("mini_missile_silo_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("mini_missile_silo"))
    }
    val FRV_MOUNTED_HMG = ITEMS.register("frv_mounted_hmg") { _ ->
        com.example.sbwhelldiver.item.FrvMountedGunItem(Item.Properties().stacksTo(1))
    }
    val SILO_DESIGNATOR = ITEMS.register("silo_designator") { _ ->
        com.example.sbwhelldiver.item.SiloDesignatorItem(Item.Properties().stacksTo(1))
    }
    val HELLBOMB_BACKPACK_STRATAGEM = ITEMS.register("hellbomb_backpack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("hellbomb_backpack"))
    }
    val HELLBOMB_BACKPACK = ITEMS.register("hellbomb_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createHellbomb(Item.Properties().stacksTo(1))
    }

    val SUPPLY_BACKPACK_STRATAGEM = ITEMS.register("supply_backpack_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("supply_backpack"))
    }
    val SUPPLY_BACKPACK = ITEMS.register("supply_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createSupply(Item.Properties().stacksTo(1))
    }

    val GUARD_DOG = ITEMS.register("guard_dog_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16), dropId("guard_dog")) }
    val GUARD_DOG_BACKPACK = ITEMS.register("guard_dog_backpack") { _ ->
        com.example.sbwhelldiver.item.StratagemBackpacks.createGuardDog(Item.Properties().stacksTo(1))
    }

    val SHIELD_GENERATOR = ITEMS.register("shield_generator_stratagem") { _ -> StratagemItem(Item.Properties().stacksTo(16),dropId("shield_generator")) }

    val BEACON: DeferredHolder<Item, Item> = ITEMS.register("stratagem_beacon") { _ ->
        com.example.sbwhelldiver.item.BeaconItem(Item.Properties().stacksTo(1))
    }

    /** 战备：机枪哨戒炮。 */
    val MACHINE_GUN_SENTRY: DeferredHolder<Item, Item> = ITEMS.register("machine_gun_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("machine_gun_sentry"))
    }

    /** 战备：加特林哨戒炮。 */
    val GATLING_SENTRY: DeferredHolder<Item, Item> = ITEMS.register("gatling_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("gatling_sentry"))
    }

    val ROCKET_SENTRY: DeferredHolder<Item, Item> = ITEMS.register("rocket_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("rocket_sentry"))
    }

    val AUTOCANNON_SENTRY: DeferredHolder<Item, Item> = ITEMS.register("autocannon_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("autocannon_sentry"))
    }

    val MORTAR_SENTRY: DeferredHolder<Item, Item> = ITEMS.register("mortar_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16), dropId("mortar_sentry"))
    }

    val GAS_MORTAR_SENTRY = ITEMS.register("gas_mortar_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("gas_mortar_sentry"))
    }
    val EMS_MORTAR_SENTRY = ITEMS.register("ems_mortar_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("ems_mortar_sentry"))
    }
    val FLAME_SENTRY = ITEMS.register("flame_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("flame_sentry"))
    }
    val LASER_SENTRY = ITEMS.register("laser_sentry_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("laser_sentry"))
    }
    val TESLA_TOWER = ITEMS.register("tesla_tower_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("tesla_tower"))
    }
    val ANTI_PERSONNEL_MINEFIELD = ITEMS.register("anti_personnel_minefield_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("anti_personnel_minefield"))
    }
    val INCENDIARY_MINEFIELD = ITEMS.register("incendiary_minefield_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("incendiary_minefield"))
    }
    val GAS_MINEFIELD = ITEMS.register("gas_minefield_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("gas_minefield"))
    }
    val ANTI_TANK_MINEFIELD = ITEMS.register("anti_tank_minefield_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("anti_tank_minefield"))
    }
    val ANTI_TANK_EMPLACEMENT = ITEMS.register("anti_tank_emplacement_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("anti_tank_emplacement"))
    }
    val HMG_EMPLACEMENT = ITEMS.register("hmg_emplacement_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("hmg_emplacement"))
    }
    val GRENADIER_BATTLEMENT = ITEMS.register("grenadier_battlement_stratagem") { _ ->
        StratagemItem(Item.Properties().stacksTo(16),dropId("grenadier_battlement"))
    }
    /** 落点实体与物品同名同命名空间，写全名免得两边改漏一个。 */
    private fun dropId(entityId: String): ResourceLocation =
        ResourceLocation.fromNamespaceAndPath(MOD_ID, entityId)
}
