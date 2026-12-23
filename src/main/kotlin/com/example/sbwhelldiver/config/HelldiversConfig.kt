package com.example.sbwhelldiver.config

import net.neoforged.neoforge.common.ModConfigSpec

enum class BlockDamageMode {
    OFF, PARTIAL, FULL;

    fun next() = entries[(ordinal + 1) % entries.size]
}

/** SERVER values are synchronized; per-world serverconfig files override defaults. */
object HelldiversConfig {
    private val builder = ModConfigSpec.Builder()
    val dropDelayTicks = builder.comment("信标显示的呼叫倒计时，实际撞地在归零后 20 tick（1 秒）；20 tick = 1 秒。",
        "空投仓出现后固定下落 95 tick（4.75 秒）；默认仍显示四秒倒计时，归零后一秒撞地。")
        .defineInRange("dropDelayTicks", 80, 0, 1200)
    val spawnHeight = builder.comment("舱体底面在落点上方的生成高度（格）。",
        "战备信标的计时空投至少使用 720 格，旧存档的低值也会采用此下限。")
        .defineInRange("spawnHeight", 720, 16, 2048)
    val fallSpeed = builder.comment("旧版本速度选项，保留供兼容；新版所有空投仓统一采用 4.75 秒下落路径。")
        .defineInRange("fallSpeed", 2.0, 0.1, 20.0)
    val brakeHeight = builder.comment("距离最终落点多少格开始喷射减速，三块外板在此阶段打开。",
        "战备信标的计时空投至少在 336 格开始制动；喷射制动约 2.2 秒。")
        .defineInRange("brakeHeight", 336.0, 2.0, 2048.0)
    val burialDepth = builder.comment(
        "钻头尖端埋入地面的深度（格）；新版模型原点到尖端为 5.5456 格。",
        "默认 5.45 留下约 0.10 格顶沿；设为 0 可检查完整舱体。",
        "旧版默认 5.3 / 5.37 会按新版模型校准到 5.45。",
        "不改变地形方块；开仓后的内部通过舱口局部深度渲染显示。")
        .defineInRange("burialDepth", 5.45, 0.0, 6.5)
    val autoRetract = builder.comment(
        "战备弹药耗尽或工作时限到达后是否自动缩回空投仓；不影响被摧毁的效果或玩家投送出仓。",
        "Automatically retract deployed stratagems when ammunition or operating time runs out.")
        .translation("config.sbw_helldiver.auto_retract")
        .define("autoRetract", true)
    val resupplyWeaponBlacklist = builder.comment(
        "不参与补给的武器 ID。TaCZ 填枪械 ID，卓越前线填物品 ID。设为 [] 可清空名单。",
        "Skip these TaCZ gun IDs or Superb Warfare item IDs when calculating ammunition grants.")
        .defineListAllowEmpty("resupplyWeaponBlacklist", listOf("zeta:mgx42", "zeta:eat411"), { "zeta:mgx42" }) {
            it is String && ':' in it && net.minecraft.resources.ResourceLocation.tryParse(it)?.let { id ->
                id.namespace.isNotEmpty() && id.path.isNotEmpty()
            } == true && !it.startsWith(':')
        }
    val resupplyAmmoBoxOnly = builder.comment(
        "补给仅填充 TaCZ 弹药盒和卓越前线备弹。未装入的弹药不会进入物品栏或掉落。",
        "Only fill TaCZ ammo boxes and SBW reserves. Do not give or drop loose ammunition.")
        .translation("config.sbw_helldiver.resupply_ammo_box_only")
        .define("resupplyAmmoBoxOnly", false)
    val infiniteTurretAmmo = builder.comment(
        "炮台与人员操作型炮位不消耗弹药或燃料；火箭仍需装填，激光过热与工作时限不受影响。",
        "Unlimited turret ammunition/fuel. Rocket reloads, laser heat and autonomous sentry lifetimes still apply.")
        .translation("config.sbw_helldiver.infinite_turret_ammo")
        .define("infiniteTurretAmmo", false)
    val stratagemExplosionBlockDamage = builder.comment(
        "独立控制战备爆炸是否破坏方块，不受 SBW 爆炸总开关影响；关闭后保留生物伤害、击退、音效与粒子。不改变本来不破坏地形的战备。",
        "Independently allow terrain-damaging stratagem explosions to destroy blocks, regardless of the SBW global setting. Disabling this preserves entity damage, knockback, sounds and particles.")
        .translation("config.sbw_helldiver.explosion_block_damage")
        .define("stratagemExplosionBlockDamage", false)
    val stratagemGroundFireClearsCover = builder.comment(
        "部分破坏：允许地火清除雪层、花草等地表覆盖物。完全破坏也会启用此行为。",
        "Partial damage: ground fire clears surface cover such as snow layers, flowers and grass. Full damage also enables this.")
        .define("stratagemGroundFireClearsCover", true)
    val sentryLifetimeTicks = builder.comment("工作时限（tick），默认 150 秒；0 表示只按弹药耗尽回收。")
        .defineInRange("sentryLifetimeTicks", 3000, 0, 240000)
    val capLifetimeTicks = builder.comment("弹出的独立盖板落地后保留多久（tick），默认 600 = 30 秒。")
        .defineInRange("capLifetimeTicks", 600, 20, 12000)
    val attackPlayers = builder.comment("兼容旧存档的选项；当前炮台始终不对玩家索敌，但子弹和爆炸可以误伤玩家。")
        .define("attackPlayers", false)
    val attackNeutralMobs = builder.comment("是否允许自动索敌选中非敌对生物。哨戒炮按部署者的敌对关系判断，并排除已驯服宠物。")
        .define("attackNeutralMobs", false)
    init {
        TurretConfigs.register(builder)
        GuardDogConfigs.register(builder)
        TargetingConfig.register(builder)
        StratagemCooldownConfig.register(builder)
        EagleConfig.register(builder)
        OrbitalConfig.register(builder)
    }
    val SPEC: ModConfigSpec = builder.build()

    fun blockDamageMode() = when {
        stratagemExplosionBlockDamage.get() -> BlockDamageMode.FULL
        stratagemGroundFireClearsCover.get() -> BlockDamageMode.PARTIAL
        else -> BlockDamageMode.OFF
    }

    fun setBlockDamageMode(mode: BlockDamageMode) {
        stratagemGroundFireClearsCover.set(mode == BlockDamageMode.PARTIAL)
        stratagemExplosionBlockDamage.set(mode == BlockDamageMode.FULL)
    }

    fun groundFireClearsCover() = stratagemGroundFireClearsCover.get() || stratagemExplosionBlockDamage.get()

    fun effectiveSentryLifetimeTicks(): Int = sentryLifetimeTicks.get().let { if (it == 12000) 3000 else it }

    fun effectiveBurialDepth(): Double {
        val value = burialDepth.get()
        return if (kotlin.math.abs(value - 5.3) < 1e-6 || kotlin.math.abs(value - 5.37) < 1e-6) 5.45 else value
    }
}
