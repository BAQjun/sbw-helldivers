package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.client.renderer.projectile.SmallCannonShellEntityRenderer
import com.atsuishio.superbwarfare.client.renderer.entity.BasicAutoAimableRenderer
import com.atsuishio.superbwarfare.entity.vehicle.base.AutoAimableEntity
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModParticles
import net.neoforged.api.distmarker.Dist
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.Mod
import net.neoforged.fml.common.EventBusSubscriber

/**
 * 客户端渲染注册。
 *
 * 三个空投仓实体都直接复用卓越前线的 [BasicAutoAimableRenderer] —— 它内部会按实体的
 * 注册名去 `assets/<命名空间>/sbw/vehicles/<id>.json` 取模型与贴图，并驱动
 * `turret` / `barrel` / `base` 这几个骨骼的旋转。我们的模型骨骼名字正好和它对得上，
 * 所以一行模型代码都不用自己写。
 */
@EventBusSubscriber(modid = MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = [Dist.CLIENT])
object ClientSetup {

    @SubscribeEvent
    fun shaders(event: net.neoforged.neoforge.client.event.RegisterShadersEvent) {
        TeslaRenderTypes.registerShaders(event)
        ShieldRenderTypes.registerShaders(event)
        AreaEffectRenderTypes.registerShaders(event)
    }

    @SubscribeEvent
    fun setup(event: net.neoforged.fml.event.lifecycle.FMLClientSetupEvent) {
        net.neoforged.fml.ModLoadingContext.get().registerExtensionPoint(
            net.neoforged.neoforge.client.gui.IConfigScreenFactory::class.java
        ) { net.neoforged.neoforge.client.gui.IConfigScreenFactory { _, parent -> HelldiversConfigScreen(parent) } }
        event.enqueueWork {
            if (net.neoforged.fml.ModList.get().isLoaded("ponder")) com.example.sbwhelldiver.client.ponder.HelldiverPonder.register()
            com.example.sbwhelldiver.survival.MachineRegistry.clientTick=MachineAudio::observe
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(com.example.sbwhelldiver.init.ModBlocks.SENTRY_FIRE.get(),net.minecraft.client.renderer.RenderType.cutout())
            net.minecraft.client.Minecraft.getInstance().mainRenderTarget.enableStencil()

        }
    }

    @SubscribeEvent
    fun menus(event:net.neoforged.neoforge.client.event.RegisterMenuScreensEvent) {
        event.register(com.example.sbwhelldiver.init.ModMenus.SAMPLE_CONTAINER.get(), ::SampleContainerScreen)
        event.register(com.example.sbwhelldiver.init.ModMenus.BEACON_LOADOUT.get(), ::BeaconLoadoutScreen)
    }

    @SubscribeEvent
    fun modelQualityPack(event: net.neoforged.neoforge.event.AddPackFindersEvent) {
        ModelQualityResources.addPack(event)
    }

    @SubscribeEvent
    fun reloadListeners(event: net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent) {
        event.registerReloadListener(ModelQualityResources)
        event.registerReloadListener(StratagemCooldownClient)
        event.registerReloadListener(net.minecraft.server.packs.resources.ResourceManagerReloadListener { FieldVolumeRenderer.requestReload() })
        event.registerReloadListener(SoundTimeline)
        event.registerReloadListener(MortarFieldAudio)
        event.registerReloadListener(WreckTextureCache)
        event.registerReloadListener(HellpodCapRenderer.Model)
        event.registerReloadListener(AntiPersonnelMineRenderer.Model)
        event.registerReloadListener(EagleRenderer.Model)
        event.registerReloadListener(DestroyerClient)
        event.registerReloadListener(BeaconModel)
        event.registerReloadListener(EquipmentBeaconRenderer.Model)
        event.registerReloadListener(MachineMesh)
        event.registerReloadListener(MachineAudio)
        event.registerReloadListener(ModelLod)
        event.registerReloadListener(MortarShellRenderer.Model)
        event.registerReloadListener(HmgFeedRenderer)
        event.registerReloadListener(LaserPostVisual)
        event.registerReloadListener(BeaconCallHud)
    }

    @SubscribeEvent
    fun particles(event: net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent) {
        event.registerSpriteSet(ModParticles.MACHINE_GUN_CASING.get()) { CasingParticle.Provider(it, CasingParticle.Kind.MACHINE_GUN) }
        event.registerSpriteSet(ModParticles.GATLING_CASING.get()) { CasingParticle.Provider(it, CasingParticle.Kind.GATLING) }
        event.registerSpriteSet(ModParticles.CANNON_CASING.get()) { CasingParticle.Provider(it, CasingParticle.Kind.CANNON) }
        event.registerSpriteSet(ModParticles.HELLPOD_JET.get()) { HellpodJetParticle.Provider(it) }
        event.registerSpriteSet(ModParticles.GAS_CLOUD.get()) { FieldMistParticle.Provider(it,false) }
        event.registerSpriteSet(ModParticles.EMS_CLOUD.get()) { FieldMistParticle.Provider(it,true) }
        event.registerSpriteSet(ModParticles.BLAST.get(), BlastParticle::Provider)
        event.registerSpriteSet(ModParticles.FLAME_STREAM.get()) { FlameStreamParticle.Provider(it,false) }
        event.registerSpriteSet(ModParticles.IGNITION_SMOKE.get()) { FlameStreamParticle.Provider(it,true) }
        event.registerSpriteSet(ModParticles.FLAME_SOOT.get()) { FlameStreamParticle.Provider(it,true,true) }
    }

    @SubscribeEvent
    fun guardDogKeys(event: net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent) {
        event.register(GuardDogVisual.key)
        event.register(StimVisual.key)
        event.register(HmgClient.frvFireRateKey)
    }

    @SubscribeEvent
    fun guardDogLayers(event: EntityRenderersEvent.AddLayers) {
        for (skin in event.skins) {
            val renderer = event.getSkin<net.minecraft.client.renderer.entity.player.PlayerRenderer>(skin) ?: continue
            renderer.addLayer(GuardDogVisual.PackLayer(renderer))
            renderer.addLayer(DirectionalShieldVisual.WornLayer(renderer))
            renderer.addLayer(BallisticShieldVisual.WornLayer(renderer))
        }
    }

    @SubscribeEvent
    fun registerRenderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerEntityRenderer(ModEntities.GUARD_DOG.get(), GuardDogVisual::DroneRenderer)
        event.registerBlockEntityRenderer(com.example.sbwhelldiver.survival.MachineRegistry.MACHINE.get(),::SampleMachineRenderer)
        event.registerBlockEntityRenderer(com.example.sbwhelldiver.survival.MachineRegistry.TACTICAL_TERMINAL.get(),::TacticalTerminalRenderer)
        event.registerEntityRenderer(ModEntities.MACHINE_CONTAINER.get(),::MachineContainerRenderer)
        event.registerEntityRenderer(ModEntities.EQUIPMENT_BEACON.get(),::EquipmentBeaconRenderer)
        event.registerEntityRenderer(ModEntities.FRV.get(), ::FrvRenderer)
        event.registerEntityRenderer(ModEntities.FRV_SUPPLY.get(), ::FrvRenderer)
        event.registerEntityRenderer(ModEntities.FRV_FLAMER.get(), ::FrvRenderer)
        event.registerEntityRenderer(ModEntities.BASTION.get(), ::BastionRenderer)
        event.registerEntityRenderer(ModEntities.STORM.get(), ::BastionRenderer)
        event.registerEntityRenderer(ModEntities.PATRIOT.get(), ::PatriotRenderer)
        event.registerEntityRenderer(ModEntities.EMANCIPATOR.get(), ::PatriotRenderer)
        event.registerEntityRenderer(ModEntities.PELICAN_DELIVERY.get(), ::PelicanDeliveryRenderer)
        event.registerEntityRenderer(ModEntities.SILO_MISSILE.get(), ::SiloMissileRenderer)
        event.registerEntityRenderer(ModEntities.HELLBOMB.get(), ::HellbombRenderer)
        event.registerEntityRenderer(ModEntities.C4_CHARGE.get(), ::C4ChargeRenderer)
        event.registerEntityRenderer(ModEntities.ARMED_HELLBOMB_BACKPACK.get(), ::ArmedHellbombBackpackRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.PLAYER_HELLPOD.get(),::HellpodRenderer)
        event.registerEntityRenderer(ModEntities.EAGLE.get(),::EagleRenderer)
        event.registerEntityRenderer(ModEntities.ORBITAL_FIELD_SHELL.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.ORBITAL_NAPALM_SHELL.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.ORBITAL_120_SHELL.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.ORBITAL_AIRBURST_SHELL.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.ORBITAL_AIRBURST_BOMBLET.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.OrbitalAirburstBombletEntity>(it,.06,.3)}
        event.registerEntityRenderer(ModEntities.ORBITAL_GATLING_ROUND.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.ORBITAL_RAILCANNON_SHELL.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.ORBITAL_SHELL.get(),{net.minecraft.client.renderer.entity.NoopRenderer(it)})
        event.registerEntityRenderer(ModEntities.EAGLE_NAPALM_BOMB.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.EagleNapalmBombEntity>(it)}
        event.registerEntityRenderer(ModEntities.EAGLE_GAS_BOMB.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.EagleGasBombEntity>(it)}
        event.registerEntityRenderer(ModEntities.EAGLE_SMOKE_BOMB.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.EagleSmokeBombEntity>(it)}
        event.registerEntityRenderer(ModEntities.EAGLE_BOMB.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.EagleBombEntity>(it)}
        event.registerEntityRenderer(ModEntities.EAGLE_CLUSTER_BOMB.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.EagleClusterBombEntity>(it,.22,1.2)}
        event.registerEntityRenderer(ModEntities.EAGLE_CLUSTER_BOMBLET.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.EagleClusterBombletEntity>(it,.08,.3)}
        event.registerEntityRenderer(ModEntities.EAGLE_110MM_ROCKET.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.Eagle110mmRocketEntity>(it,.09,1.5)}
        event.registerEntityRenderer(ModEntities.EAGLE_500KG_BOMB.get()){EagleBombRenderer<com.example.sbwhelldiver.entity.Eagle500kgBombEntity>(it,.55,2.4)}
        // Use the same native shell renderer as SBW's A-10A GAU-8/A.
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(ModEntities.EAGLE_CANNON_ROUND.get(),::SmallCannonShellEntityRenderer)
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(ModEntities.PELICAN_CANNON_ROUND.get(), ::SmallCannonShellEntityRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.SHIELD_GENERATOR.get(),::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.GRENADIER_BATTLEMENT.get(),::HellpodRenderer)
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(ModEntities.GRENADIER_GRENADE.get(),::GrenadierGrenadeRenderer)
        event.registerEntityRenderer(ModEntities.GRENADIER_WALL_PANEL.get(),::GrenadierWallPanelRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.ANTI_TANK_EMPLACEMENT.get(),::HellpodRenderer)
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(ModEntities.ANTI_TANK_EMPLACEMENT_SHELL.get(),::SentryCannonShellRenderer)
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(ModEntities.BASTION_SHELL.get(),::SentryCannonShellRenderer)
        event.registerEntityRenderer(ModEntities.PATRIOT_ROCKET.get(), SuperbWarfareRenderApi::sentryRocketRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.HMG_EMPLACEMENT.get(),::HellpodRenderer)
        // 显式写出类型参数 `AutoAimableEntity`：渲染器的泛型参数是
        // `GeoVehicleRenderer<AutoAimableEntity>`，不写的话 Kotlin 会从渲染器那边
        // 反推 T，再拿它去卡实体类型，报「EntityType<SentryHellpodEntity> 与
        // EntityType<out T> 不匹配」。
        event.registerEntityRenderer<AutoAimableEntity>(
            ModEntities.MACHINE_GUN_SENTRY.get(),
            ::HellpodRenderer,
        )
        event.registerEntityRenderer<AutoAimableEntity>(
            ModEntities.GATLING_SENTRY.get(),
            ::HellpodRenderer,
        )
        // 补给仓同样继承自 AutoAimableEntity，只是数据里没有武器，索敌自然什么都不做。
        event.registerEntityRenderer<AutoAimableEntity>(
            ModEntities.SUPPLY_HELLPOD.get(),
            ::HellpodRenderer,
        )

        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.ITEM_DELIVERY_HELLPOD.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.RESUPPLY_HELLPOD.get(), ::HellpodRenderer)
        event.registerEntityRenderer(ModEntities.SUPPLY_CASE.get(), ::SupplyCaseRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.ROCKET_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.AUTOCANNON_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.MORTAR_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer(ModEntities.MORTAR_SHELL.get(), ::MortarShellRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.GAS_MORTAR_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.EMS_MORTAR_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.FLAME_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.LASER_SENTRY.get(), ::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.TESLA_TOWER.get(), ::HellpodRenderer)
        event.registerEntityRenderer(ModEntities.GROUND_FIRE.get(),::GroundFireRenderer)
        event.registerEntityRenderer<com.example.sbwhelldiver.entity.MortarShellEntity>(ModEntities.GAS_MORTAR_SHELL.get(), ::MortarShellRenderer)
        event.registerEntityRenderer<com.example.sbwhelldiver.entity.MortarShellEntity>(ModEntities.EMS_MORTAR_SHELL.get(), ::MortarShellRenderer)
        event.registerEntityRenderer(ModEntities.MORTAR_FIELD.get(),::MortarFieldRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.ANTI_PERSONNEL_MINEFIELD.get(),::HellpodRenderer)
        event.registerEntityRenderer(ModEntities.ANTI_PERSONNEL_MINE.get(),::AntiPersonnelMineRenderer)
        event.registerEntityRenderer(ModEntities.INCENDIARY_MINE.get(),::AntiPersonnelMineRenderer)
        event.registerEntityRenderer(ModEntities.GAS_MINE.get(),::AntiPersonnelMineRenderer)
        event.registerEntityRenderer(ModEntities.ANTI_TANK_MINE.get(),::AntiPersonnelMineRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.ANTI_TANK_MINEFIELD.get(),::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.INCENDIARY_MINEFIELD.get(),::HellpodRenderer)
        event.registerEntityRenderer<AutoAimableEntity>(ModEntities.GAS_MINEFIELD.get(),::HellpodRenderer)
        event.registerEntityRenderer(ModEntities.HELLPOD_CAP.get(), ::HellpodCapRenderer)
        event.registerEntityRenderer(ModEntities.SENTRY_BULLET.get(), ::SentryBulletRenderer)
        event.registerEntityRenderer(ModEntities.SENTRY_ROCKET.get(), SuperbWarfareRenderApi::sentryRocketRenderer)
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(
            ModEntities.SENTRY_CANNON_SHELL.get(), ::SentryCannonShellRenderer)
        event.registerEntityRenderer<com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>(
            ModEntities.EMANCIPATOR_SHELL.get(), ::SentryCannonShellRenderer)


        // 飞行中的信标使用闭合三维球体。
        event.registerEntityRenderer(
            ModEntities.STRATAGEM_BEACON.get(),
            ::BeaconProjectileRenderer,
        )

        event.registerEntityRenderer(ModEntities.ORBITAL_LASER.get(), ::OrbitalLaserRenderer)

        // 落点同时绘制信标展开、颜色光束和抵达倒计时。
        event.registerEntityRenderer(
            ModEntities.STRATAGEM_MARKER.get(),
            ::BeaconMarkerRenderer,
        )
    }
}
