package com.example.sbwhelldiver.gametest;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.example.sbwhelldiver.client.BeaconCallHud;
import com.example.sbwhelldiver.entity.ItemDeliveryHellpodEntity;
import com.example.sbwhelldiver.init.ModEntities;
import com.example.sbwhelldiver.init.ModItems;
import com.example.sbwhelldiver.item.BallisticShield;
import com.example.sbwhelldiver.stratagem.Stratagems;
import com.mojang.blaze3d.platform.NativeImage;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.input.AimKey;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

import java.io.IOException;

/** Isolated render check exercising the real client, guns, shield and airdrop. */
@EventBusSubscriber(modid = "sbw_helldiver", value = Dist.CLIENT)
public final class BallisticShieldClientTest {
    private static final Logger LOG = LoggerFactory.getLogger("sbw_helldiver");
    private static final String ID = "ballistic_shield";
    private static final String WORLD = "ballistic-shield-qa";
    private static final long LAUNCH = System.currentTimeMillis();
    private static boolean started;
    private static int ticks;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("sbw_helldiver.ballisticShieldTests")) return;
        var mc = Minecraft.getInstance();
        if (System.currentTimeMillis() - LAUNCH > 300_000) {
            LOG.error("BALLISTIC_SHIELD_CLIENT_TIMEOUT");
            mc.stop();
            return;
        }
        if (!started && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            started = true;
            mc.options.pauseOnLostFocus = false;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.createWorldOpenFlows().createFreshLevel(WORLD,
                new LevelSettings("Ballistic shield QA", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(13L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                    .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            return;
        }
        var player = mc.player;
        var server = mc.getSingleplayerServer();
        if (player == null || server == null || mc.screen != null) return;
        ++ticks;
        if (ticks == 1) {
            var definition = Stratagems.INSTANCE.get(ID);
            check(definition != null, "Missing shield stratagem");
            verifyIcon(mc, definition.getIcon(), false);
            verifyIcon(mc, location("sbw_helldiver", "textures/gui/stratagem/" + ID + ".png"), true);
            server.execute(() -> {
                var world = server.overworld();
                world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
                world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                world.setDayTime(6000);
                for (int x = -12; x <= 12; x++) {
                    for (int z = -16; z <= 12; z++) world.setBlock(new BlockPos(x, 79, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                }
                for (int x = -4; x <= 4; x++) {
                    for (int y = 80; y <= 83; y++) world.setBlock(new BlockPos(x, y, -13), Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState(), 3);
                }
                var subject = server.getPlayerList().getPlayer(player.getUUID());
                subject.setGameMode(GameType.CREATIVE);
                subject.teleportTo(world, .5, 80, 4.5, 180, 0);
                subject.getInventory().selected = 0;
                subject.getInventory().setItem(0, gun("p90"));
                subject.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ModItems.INSTANCE.getBALLISTIC_SHIELD().get()));
                subject.getInventory().setItem(1, new ItemStack(ModItems.INSTANCE.getBALLISTIC_SHIELD_STRATAGEM().get()));
                subject.getInventory().setItem(2, gun("ak47"));
            });
        }
        var gunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
        if (ticks >= 40 && ticks <= 217) player.getInventory().selected = 0;
        if (ticks >= 115 && ticks <= 205 && !gunOperator.isAim()) gunOperator.aim(true);
        switch (ticks) {
            case 84 -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            case 94 -> capture(mc, "00-p90-third-person-folded");
            case 96 -> mc.options.setCameraType(CameraType.FIRST_PERSON);
            case 100 -> {
                check(BallisticShield.INSTANCE.canAim(player), "P90 did not enable the shield");
                capture(mc, "01-p90-folded");
            }
            case 115 -> AimKey.onAimControllerPress(true);
            case 138 -> {
                LOG.info("BALLISTIC_SHIELD_AIM active={} window={} camera={} stack={}",
                    gunOperator.isAim(), mc.isWindowActive(), mc.options.getCameraType(), player.getMainHandItem());
                check(BallisticShieldVisual.shieldSight(), "P90 aiming did not engage the shield sight before firing");
                capture(mc, "02-p90-shield-ads");
            }
            case 148 -> {
                var result = gunOperator.shoot();
                check(result == ShootResult.SUCCESS, "P90 shot failed: " + result);
                check(BallisticShieldVisual.shieldSight(), "P90 shot displaced shield ADS");
            }
            case 149 -> capture(mc, "03-p90-after-shot");
            case 169 -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            case 198 -> capture(mc, "04-p90-third-person-raised");
            case 206 -> {
                AimKey.onAimControllerPress(false);
                gunOperator.aim(false);
            }
            case 218 -> player.getInventory().selected = 2;
            case 247 -> {
                check(BallisticShield.INSTANCE.onBack(player) != null, "Rifle did not stow the offhand shield");
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            case 262 -> capture(mc, "05-rifle-shield-on-back");
            case 270 -> {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                server.execute(() -> {
                    var world = server.overworld();
                    var marker = ModEntities.INSTANCE.getSTRATAGEM_MARKER().get().create(world);
                    marker.setPos(.5, 80, -6.5);
                    var shield = Stratagems.INSTANCE.get(ID);
                    marker.configure(shield.getDropId(), 135, player.getUUID(), Direction.UP, 80, shield.getCategory().getBeamColor());
                    world.addFreshEntity(marker);
                });
            }
            case 305 -> {
                var label = BeaconCallHud.INSTANCE.getLabel();
                check(label != null && ID.equals(label.getIconKey()), "Airdrop did not project the ballistic shield HUD");
                capture(mc, "06-asset-airdrop-hud");
            }
            case 470 -> {
                boolean landed = false;
                for (var entity : mc.level.entitiesForRendering()) {
                    if (entity instanceof ItemDeliveryHellpodEntity pod && pod.getY() < 81 &&
                        pod.item(ItemDeliveryHellpodEntity.Side.FRONT).is(ModItems.INSTANCE.getBALLISTIC_SHIELD().get())) {
                        landed = true;
                        break;
                    }
                }
                check(landed, "Item hellpod did not deliver the ballistic shield");
                capture(mc, "07-ballistic-shield-delivered");
                LOG.info("BALLISTIC_SHIELD_CLIENT_PASSED p90_aim_before_fire=true p90_fired=true rifle_stowed=true icons=true airdrop=true");
                mc.stop();
            }
        }
    }

    private static ItemStack gun(String id) {
        return GunItemBuilder.create().setId(location("tacz", id)).setAmmoCount(15)
            .setAmmoInBarrel(true).setFireMode(FireMode.AUTO).build();
    }

    private static ResourceLocation location(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static void verifyIcon(Minecraft mc, ResourceLocation path, boolean mask) {
        try (var stream = mc.getResourceManager().getResourceOrThrow(path).open();
             var image = NativeImage.read(stream)) {
            check(image.getWidth() == 64 && image.getHeight() == 64, "Unexpected icon dimensions: " + path);
            int centerShield = image.getPixelRGBA(11, 36);
            int centerPack = image.getPixelRGBA(47, 35);
            int corner = image.getPixelRGBA(0, 0);
            if (mask) {
                check(centerShield == -1 && centerPack == -1 && (corner >>> 24) == 0, "Unexpected HUD mask: " + path);
            } else {
                check(centerShield == 0xffdae9e9 && centerPack == 0xffd8be50 && corner == 0xff24160a, "Unexpected stratagem palette: " + path);
            }
        } catch (IOException error) {
            throw new AssertionError("Could not load shield icon " + path, error);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void capture(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, label + ".png", mc.getMainRenderTarget(),
            message -> LOG.info("BALLISTIC_SHIELD_SCREENSHOT {} {}", label, message.getString()));
    }
}
