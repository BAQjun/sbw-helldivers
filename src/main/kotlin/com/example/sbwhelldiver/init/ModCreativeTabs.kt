package com.example.sbwhelldiver.init

import com.example.sbwhelldiver.MOD_ID
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.registries.DeferredRegister
import net.neoforged.neoforge.registries.DeferredHolder

/**
 * 创造模式标签页。
 *
 * 战备物品目前**只从这里拿**，没有合成配方 —— 先把功能跑通、数值好调，
 * 等玩法定型再考虑加配方。
 */
object ModCreativeTabs {

    val TABS: DeferredRegister<CreativeModeTab> =
        DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID)

    val MAIN: DeferredHolder<CreativeModeTab, CreativeModeTab> = TABS.register("main") { _ ->
        CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.${MOD_ID}.main"))
            .icon { ItemStack(ModItems.BEACON.get()) }
            .displayItems { _, output ->
                output.accept(ModItems.TACTICAL_TERMINAL.get())
                output.accept(ModItems.SAMPLE_CONTAINER.get());output.accept(ModItems.STIM_CONTAINER.get());output.accept(ModItems.COMMON_SAMPLE.get());output.accept(ModItems.RARE_SAMPLE.get());output.accept(ModItems.SUPER_SAMPLE.get())
                output.accept(ModItems.BIOPROCESSOR_CONTAINER.get());output.accept(ModItems.REFINERY_CONTAINER.get())
                output.accept(ItemStack(ModItems.BEACON.get()).also { com.example.sbwhelldiver.survival.BeaconEnergy.set(it,com.example.sbwhelldiver.survival.BeaconEnergy.capacity()) })
                output.accept(ModItems.ORBITAL_GAS_STRIKE.get())
                output.accept(ModItems.ORBITAL_EMS_STRIKE.get())
                output.accept(ModItems.ORBITAL_SMOKE_STRIKE.get())
                output.accept(ModItems.ORBITAL_NAPALM_BARRAGE.get())
                output.accept(ModItems.ORBITAL_120MM_BARRAGE.get())
                output.accept(ModItems.ORBITAL_380MM_BARRAGE.get())
                output.accept(ModItems.ORBITAL_WALKING_BARRAGE.get())
                output.accept(ModItems.ORBITAL_GATLING_BARRAGE.get())
                output.accept(ModItems.ORBITAL_AIRBURST_STRIKE.get())
                output.accept(ModItems.ORBITAL_RAILCANNON_STRIKE.get())
                output.accept(ModItems.ORBITAL_LASER.get())
                output.accept(ModItems.ORBITAL_PRECISION_STRIKE.get())
                output.accept(ModItems.EAGLE_CLUSTER_BOMB.get())
                output.accept(ModItems.EAGLE_110MM_ROCKET_PODS.get())
                output.accept(ModItems.EAGLE_500KG_BOMB.get())
                output.accept(ModItems.EAGLE_NAPALM.get())
                output.accept(ModItems.EAGLE_GAS.get())
                output.accept(ModItems.EAGLE_SMOKE.get())
                output.accept(ModItems.EAGLE_AIRSTRIKE.get())
                output.accept(ModItems.EAGLE_STRAFING_RUN.get())
                output.accept(ModItems.FRV_STRATAGEM.get())
                output.accept(ModItems.FRV_SUPPLY_STRATAGEM.get())
                output.accept(ModItems.FRV_FLAMER_STRATAGEM.get())
                output.accept(ModItems.BASTION_STRATAGEM.get())
                output.accept(ModItems.STORM_STRATAGEM.get())
                output.accept(ModItems.PATRIOT_STRATAGEM.get())
                output.accept(ModItems.EMANCIPATOR_STRATAGEM.get())
                output.accept(ModItems.SUPPLY_BACKPACK_STRATAGEM.get())
                output.accept(ModItems.SUPPLY_BACKPACK.get())
                output.accept(ModItems.C4_BACKPACK_STRATAGEM.get())
                output.accept(ModItems.C4_BACKPACK.get())
                output.accept(ModItems.SOLO_SILO_STRATAGEM.get())
                output.accept(ModItems.HELLBOMB_BACKPACK_STRATAGEM.get())
                output.accept(ModItems.HELLBOMB_BACKPACK.get())
                output.accept(ModItems.JUMP_PACK_STRATAGEM.get())
                output.accept(ModItems.JUMP_PACK.get())
                output.accept(ModItems.HOVER_PACK_STRATAGEM.get())
                output.accept(ModItems.HOVER_PACK.get())
                output.accept(ModItems.WARP_PACK_STRATAGEM.get())
                output.accept(ModItems.WARP_PACK.get())
                output.accept(ModItems.SHIELD_PACK_STRATAGEM.get())
                output.accept(ModItems.SHIELD_PACK.get())
                output.accept(ModItems.DIRECTIONAL_SHIELD_STRATAGEM.get())
                output.accept(ModItems.DIRECTIONAL_SHIELD.get())
                output.accept(ModItems.BALLISTIC_SHIELD_STRATAGEM.get())
                output.accept(ModItems.BALLISTIC_SHIELD.get())
                output.accept(ModItems.GUARD_DOG.get())
                output.accept(ModItems.GUARD_DOG_BACKPACK.get())
                output.accept(ModItems.LASER_GUARD_DOG.get())
                output.accept(ModItems.LASER_GUARD_DOG_BACKPACK.get())
                output.accept(ModItems.STUN_GUARD_DOG.get())
                output.accept(ModItems.STUN_GUARD_DOG_BACKPACK.get())
                output.accept(ModItems.FLAME_GUARD_DOG.get())
                output.accept(ModItems.FLAME_GUARD_DOG_BACKPACK.get())
                output.accept(ModItems.GAS_GUARD_DOG.get())
                output.accept(ModItems.GAS_GUARD_DOG_BACKPACK.get())
                output.accept(ModItems.SHIELD_GENERATOR.get())
                output.accept(ModItems.GRENADIER_BATTLEMENT.get())
                output.accept(ModItems.HMG_EMPLACEMENT.get())
                output.accept(ModItems.ANTI_TANK_EMPLACEMENT.get())
                output.accept(ModItems.MACHINE_GUN_SENTRY.get())
                output.accept(ModItems.GATLING_SENTRY.get())
                output.accept(ModItems.ROCKET_SENTRY.get())
                output.accept(ModItems.AUTOCANNON_SENTRY.get())
                output.accept(ModItems.MORTAR_SENTRY.get())
                output.accept(ModItems.GAS_MORTAR_SENTRY.get())
                output.accept(ModItems.EMS_MORTAR_SENTRY.get())
                output.accept(ModItems.FLAME_SENTRY.get())
                output.accept(ModItems.LASER_SENTRY.get())
                output.accept(ModItems.TESLA_TOWER.get())
                output.accept(ModItems.ANTI_PERSONNEL_MINEFIELD.get())
                output.accept(ModItems.INCENDIARY_MINEFIELD.get())
                output.accept(ModItems.GAS_MINEFIELD.get())
                output.accept(ModItems.ANTI_TANK_MINEFIELD.get())
            }
            .build()
    }
}
