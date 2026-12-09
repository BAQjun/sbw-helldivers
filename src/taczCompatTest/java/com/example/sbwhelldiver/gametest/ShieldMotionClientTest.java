package com.example.sbwhelldiver.gametest;

import com.example.sbwhelldiver.init.ModItems;
import com.example.sbwhelldiver.item.BallisticShield;
import com.example.sbwhelldiver.item.DirectionalShield;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Isolated client capture of first-person shield motion: sprint carry and directional reload handoff. */
@EventBusSubscriber(modid = "sbw_helldiver", value = Dist.CLIENT)
public final class ShieldMotionClientTest {
    private static final Logger LOG = LoggerFactory.getLogger("sbw_helldiver");
    private static final String WORLD = "shield-motion-qa";
    private static final long LAUNCH = System.currentTimeMillis();
    private static boolean started;
    private static int ticks;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("sbw_helldiver.shieldMotionTests")) return;
        var mc = Minecraft.getInstance();
        if (System.currentTimeMillis() - LAUNCH > 420_000) {
            LOG.error("SHIELD_MOTION_TIMEOUT");
            mc.stop();
            return;
        }
        if (!started && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            started = true;
            mc.options.pauseOnLostFocus = false;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.createWorldOpenFlows().createFreshLevel(WORLD,
                new LevelSettings("Shield motion QA", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(21L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                    .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            return;
        }
        var player = mc.player;
        var server = mc.getSingleplayerServer();
        if (player == null || server == null || mc.screen != null) return;
        ++ticks;
        if (ticks == 1) {
            server.execute(() -> {
                var world = server.overworld();
                world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
                world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                world.setDayTime(6000);
                for (int x = -14; x <= 14; x++) {
                    for (int z = -22; z <= 14; z++) world.setBlock(new BlockPos(x, 79, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                }
                for (int x = -4; x <= 4; x++) {
                    for (int y = 80; y <= 83; y++) world.setBlock(new BlockPos(x, y, -23), Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState(), 3);
                }
                var subject = server.getPlayerList().getPlayer(player.getUUID());
                subject.setGameMode(GameType.CREATIVE);
                subject.teleportTo(world, .5, 80, 4.5, 180, 0);
                subject.getInventory().selected = 0;
                subject.getInventory().setItem(0, gun("p90"));
                subject.getInventory().setItem(1, new ItemStack(ModItems.INSTANCE.getDIRECTIONAL_SHIELD().get()));
                subject.getInventory().setItem(2, new ItemStack(ModItems.INSTANCE.getBALLISTIC_SHIELD().get()));
            });
        }
        var operator = IClientPlayerGunOperator.fromLocalPlayer(player);

        // Ballistic shield: sprint carry.
        if (ticks == 20) server.execute(() -> player.setItemInHand(InteractionHand.OFF_HAND,
            new ItemStack(ModItems.INSTANCE.getBALLISTIC_SHIELD().get())));
        if (ticks >= 30 && ticks <= 96) sprint(mc, true);
        if (ticks == 25) capture(mc, player, "00-ballistic-idle");
        if (ticks == 55) capture(mc, player, "10-ballistic-sprint-a");
        if (ticks == 70) capture(mc, player, "11-ballistic-sprint-b");
        if (ticks == 85) capture(mc, player, "12-ballistic-sprint-c");
        if (ticks == 96) sprint(mc, false);

        // Directional shield: sprint carry, then aim and reload handoff.
        if (ticks == 104) server.execute(() -> player.setItemInHand(InteractionHand.OFF_HAND,
            new ItemStack(ModItems.INSTANCE.getDIRECTIONAL_SHIELD().get())));
        if (ticks == 109) capture(mc, player, "01-directional-idle");
        if (ticks >= 112 && ticks <= 160) sprint(mc, true);
        if (ticks == 132) capture(mc, player, "20-directional-sprint-a");
        if (ticks == 147) capture(mc, player, "21-directional-sprint-b");
        if (ticks == 160) sprint(mc, false);
        if (ticks >= 168 && ticks <= 300 && !operator.isAim()) operator.aim(true);
        if (ticks == 185) capture(mc, player, "22-directional-aim");
        if (ticks == 195) {
            operator.reload();
            LOG.info("SHIELD_MOTION_RELOAD_STARTED aiming={}", operator.isAim());
        }
        if (ticks >= 195 && ticks <= 275 && (ticks - 195) % 2 == 0) {
            capture(mc, player, String.format("30-reload-%03d", ticks - 195));
        }
        if (ticks == 300) {
            LOG.info("SHIELD_MOTION_CAPTURED ballistic={} directional={} reload_frames={}",
                BallisticShield.INSTANCE.canAim(player), DirectionalShield.INSTANCE.canAim(player), 21);
            mc.stop();
        }
    }

    private static void sprint(Minecraft mc, boolean held) {
        mc.options.keyUp.setDown(held);
        mc.options.keySprint.setDown(held);
        var player = mc.player;
        if (player != null && held) player.setSprinting(true);
    }

    private static ItemStack gun(String id) {
        return GunItemBuilder.create().setId(ResourceLocation.fromNamespaceAndPath("tacz", id)).setAmmoCount(15)
            .setAmmoInBarrel(true).setFireMode(FireMode.AUTO).build();
    }

    private static void capture(Minecraft mc, net.minecraft.client.player.LocalPlayer player, String label) {
        LOG.info("SHIELD_MOTION_FRAME {} sprint={} walk={} tick={}",
            label, player.isSprinting(), player.walkAnimation.speed(), ticks);
        Screenshot.grab(mc.gameDirectory, label + ".png", mc.getMainRenderTarget(),
            message -> LOG.info("SHIELD_MOTION_SCREENSHOT {} {}", label, message.getString()));
    }
}
