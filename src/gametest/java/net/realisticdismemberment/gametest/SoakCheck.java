package net.realisticdismemberment.gametest;

import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.client.combat.ClientGuard;
import net.realisticdismemberment.combat.server.MobAttackController;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * A long fight to shake out errors ({@code -PvisualMode=soak}): night, hard difficulty, mobs of every supported kind armed
 * at random as in a real game, a player who fights by itself with real input (blows in every direction, thrusts, blocks,
 * stance changes, weapon changes, first and third person), limbs cut off now and then, mobs re-summoned as they die.
 * Logs counts every 20 s; errors are found in the log afterwards.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class SoakCheck {
    private static final boolean ENABLED = "soak".equals(System.getProperty("realisticdismemberment.visualcheck"));
    private static final int END = 4400;
    private static final String[] WEAPONS = {"iron_sword", "iron_axe", "mace", "trident", "diamond_sword", "stone_axe"};
    private static int ticks;
    private static int attackLeft;
    private static int guardLeft;
    private static double dx;
    private static double dy;
    private static int playerHits;
    private static int playerHurt;
    private static int deaths;
    private static boolean listening;

    private SoakCheck() {}

    private static void command(Minecraft mc, String command) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            var source = server.createCommandSourceStack().withPermission(4).withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
            server.getCommands().performPrefixedCommand(source, command);
        });
    }

    private static void summonWave(Minecraft mc) {
        String[] kinds = {"zombie", "zombie", "zombie", "zombie", "husk", "zombie_villager", "skeleton", "skeleton", "skeleton", "stray",
                "wither_skeleton", "vindicator", "drowned", "piglin_brute", "creeper", "spider"};
        for (int i = 0; i < kinds.length; i++) {
            double a = i * Math.PI * 2.0 / kinds.length;
            command(mc, String.format(java.util.Locale.ROOT, "summon %s %.1f -60 %.1f", kinds[i], 0.5 + Math.cos(a) * 9.0, 0.5 + Math.sin(a) * 9.0));
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
                if (e.getEntity().level().isClientSide) {
                    return;
                }
                if (e.getSource().getEntity() instanceof ServerPlayer) {
                    playerHits++;
                }
                if (e.getEntity() instanceof ServerPlayer) {
                    playerHurt++;
                }
            });
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDeathEvent e) -> {
                if (!e.getEntity().level().isClientSide && e.getEntity() instanceof Mob) {
                    deaths++;
                }
            });
        }
        ticks++;
        int t = ticks;
        var rnd = mc.player.getRandom();
        if (t == 40) {
            // the real game: weapons and stances for new mobs at random
            mc.getSingleplayerServer().execute(() -> {
                DismembermentConfig.MOB_SPAWN_WEAPONS.set(true);
                DismembermentConfig.ZOMBIE_WEAPON_CHANCE.set(0.6);
                DismembermentConfig.SKELETON_MELEE_CHANCE.set(0.5);
                DismembermentConfig.MOB_STANCE_CHANCE.set(0.5);
            });
            for (String c : new String[] {"difficulty hard", "gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set midnight",
                    "weather clear 100000", "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 0", "gamemode survival",
                    "item replace entity @s weapon.mainhand with minecraft:iron_sword", "item replace entity @s armor.chest with minecraft:iron_chestplate",
                    "item replace entity @s armor.legs with minecraft:chainmail_leggings", "effect give @s resistance infinite 3 true",
                    "effect give @s regeneration infinite 4 true", "effect give @s saturation infinite 0 true", "effect give @s night_vision infinite 0 true"}) {
                command(mc, c);
            }
        }
        if (t == 60 || (t % 900 == 0 && t < END - 300)) {
            summonWave(mc);
        }
        if (t < 80 || t > END) {
            if (t == END + 1) {
                RealisticDismemberment.LOGGER.info("SOAK done: player hits {}, player hurt {}, mob deaths {}, mob blows started {} struck {} stopped {}",
                        playerHits, playerHurt, deaths, MobAttackController.STATS[0], MobAttackController.STATS[1], MobAttackController.STATS[2]);
                mc.stop();
            }
            return;
        }
        // stay in the arena (chasing mobs would otherwise lead the player away until they lose interest, as in vanilla)
        if (t % 100 == 0 && mc.player.position().horizontalDistance() > 8.0) {
            command(mc, "tp @s 0.5 -60 0.5");
        }
        // look at the nearest hostile creature
        Mob target = mc.level.getEntitiesOfClass(Monster.class, mc.player.getBoundingBox().inflate(14), Mob::isAlive).stream()
                .min(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(mc.player))).orElse(null);
        if (target != null) {
            var d = target.getEyePosition().subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y - 0.4, Math.sqrt(d.x * d.x + d.z * d.z))));
            if (mc.player.distanceTo(target) > 3.0 && t % 3 == 0) {
                mc.player.setDeltaMovement(mc.player.getLookAngle().multiply(0.25, 0.0, 0.25));
            }
        }
        // fight: attack (with a random gesture or a thrust), or hold the guard
        if (attackLeft > 0) {
            mc.mouseHandler.accumulatedDX += dx;
            mc.mouseHandler.accumulatedDY += dy;
            if (--attackLeft == 0) {
                KeyMapping.set(mc.options.keyAttack.getKey(), false);
            }
        } else if (guardLeft > 0) {
            if (--guardLeft == 0) {
                KeyMapping.set(mc.options.keyUse.getKey(), false);
            }
        } else if (t % 7 == 0 && target != null && mc.player.distanceTo(target) < 4.5) {
            if (rnd.nextFloat() < 0.3F) {
                guardLeft = 8 + rnd.nextInt(20);
                KeyMapping.set(mc.options.keyUse.getKey(), true);
            } else {
                attackLeft = 4 + rnd.nextInt(14);
                dx = (rnd.nextInt(3) - 1) * 9.0;
                dy = (rnd.nextInt(3) - 1) * 9.0;
                KeyMapping.click(mc.options.keyAttack.getKey());
                KeyMapping.set(mc.options.keyAttack.getKey(), true);
                if (dx == 0 && dy == 0) {
                    NeoForge.EVENT_BUS.post(new InputEvent.MouseScrollingEvent(-1.0, 0.0, false, false, false, mc.mouseHandler.xpos(), mc.mouseHandler.ypos()));
                }
            }
        }
        if (t % 400 == 0) {
            KeyMapping.click(ClientGuard.STANCE_KEY.getKey());
        }
        if (t % 600 == 300) {
            command(mc, "item replace entity @s weapon.mainhand with minecraft:" + WEAPONS[(t / 600) % WEAPONS.length]);
        }
        if (t % 350 == 0) {
            mc.options.setCameraType(mc.options.getCameraType() == CameraType.FIRST_PERSON ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
        }
        if (t % 500 == 250) {
            String[] parts = {"left_arm", "right_forearm", "left_leg", "head", "right_thigh"};
            command(mc, "dismemberment sever @e[type=!player,distance=..12,limit=1,sort=random] " + parts[rnd.nextInt(parts.length)]);
        }
        if (t == 2300 || t == 3500) {
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayers().get(0);
                RealisticDismemberment.LOGGER.info("SOAK diag t={} player at {}", t, p.blockPosition());
                for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(64), Mob::isAlive)) {
                    RealisticDismemberment.LOGGER.info("SOAK diag {} at {} dist {} target {} navDone {} swinging {} stance {} states {} speed {} holds {} noAi {}",
                            m.getType().toShortString(), m.blockPosition(), String.format("%.1f", m.distanceTo(p)),
                            m.getTarget() == null ? null : m.getTarget().getType().toShortString(), m.getNavigation().isDone(),
                            MobAttackController.swinging(m), net.realisticdismemberment.combat.guard.Guard.stance(m),
                            net.realisticdismemberment.combat.CombatStates.states(m),
                            String.format("%.3f", m.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)),
                            m.getMainHandItem().getItem(), m.isNoAi());
                }
            });
        }
        if (t % 1100 == 0) {
            Screenshot.grab(mc.gameDirectory, "soak_" + t + ".png", mc.getMainRenderTarget(), m -> { });
        }
        if (t % 400 == 0) {
            RealisticDismemberment.LOGGER.info("SOAK t={}: player hits {}, hurt {}, deaths {}, mob blows {}/{}/{}, mobs near {}", t, playerHits, playerHurt, deaths,
                    MobAttackController.STATS[0], MobAttackController.STATS[1], MobAttackController.STATS[2],
                    mc.level.getEntitiesOfClass(Mob.class, mc.player.getBoundingBox().inflate(20)).size());
        }
    }
}
