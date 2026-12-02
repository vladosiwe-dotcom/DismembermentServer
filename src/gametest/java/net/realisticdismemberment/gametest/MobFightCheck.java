package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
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
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.client.combat.ClientAttackController;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.server.MobAttackController;

/**
 * Real client against real mobs with their own AI ({@code -PvisualMode=mobfight}): an armed zombie walks up and
 * swings at the player; first the player takes the blows, then holds the guard (block), then raises the guard only when
 * it sees the zombie's swing released on its own screen (a parry by reaction, through the network); then a skeleton with
 * a sword. Logs every blow and guard result and takes screenshots of the mob's wind-up and blow.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class MobFightCheck {
    private static final boolean ENABLED = "mobfight".equals(System.getProperty("realisticdismemberment.visualcheck"));
    private static final List<String> REPORT = new ArrayList<>();
    private static int ticks;
    private static boolean listening;
    private static int mode; // 0 take blows, 1 hold guard, 2 parry by reaction
    private static long lastRelease = -1;
    private static int guardTimer;
    private static int shots;

    private MobFightCheck() {}

    private static void command(Minecraft mc, String command) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            var source = server.createCommandSourceStack().withPermission(4).withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
            server.getCommands().performPrefixedCommand(source, command);
        });
    }

    private static void log(String line) {
        REPORT.add(line);
        RealisticDismemberment.LOGGER.info("MOB-FIGHT {}", line);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        if (!listening) {
            listening = true;
            Guard.addListener((defender, kind, attacker, before, after) -> {
                if (!defender.level().isClientSide && defender instanceof ServerPlayer) {
                    log(String.format("player %s %s's blow: %.1f -> %.1f", kind == GuardEffectPayload.PARRY ? "PARRIED" : kind == GuardEffectPayload.BLOCK ? "BLOCKED" : "GUARD BROKEN by",
                            attacker.getType().toShortString(), before, after));
                }
            });
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
                if (!e.getEntity().level().isClientSide && e.getEntity() instanceof Mob victim && e.getSource().getEntity() instanceof ServerPlayer) {
                    log(String.format("player hit the %s for %.1f", victim.getType().toShortString(), e.getNewDamage()));
                }
                if (!e.getEntity().level().isClientSide && e.getEntity() instanceof ServerPlayer && e.getSource().getEntity() instanceof Mob m) {
                    log(String.format("player hit by %s for %.1f (mode %d)", m.getType().toShortString(), e.getNewDamage(), mode));
                }
            });
        }
        ticks++;
        int t = ticks;
        if (t == 40) {
            for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set noon", "weather clear 100000",
                    "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 5", "item replace entity @s weapon.mainhand with minecraft:iron_sword",
                    "gamemode survival", "effect give @s resistance infinite 2 true", "effect give @s regeneration infinite 3 true",
                    "effect give @s saturation infinite 0 true"}) {
                command(mc, c);
            }
        }
        if (t == 55) {
            command(mc, "kill @e[type=!player]");
            command(mc, "summon zombie 0.5 -60 5.5 {Silent:1b,PersistenceRequired:1b,HandItems:[{id:\"minecraft:iron_sword\",count:1},{}],"
                    + "ArmorItems:[{},{},{},{id:\"minecraft:leather_helmet\",count:1}],attributes:[{id:\"minecraft:generic.max_health\",base:400.0d}],Health:400f}");
        }
        if (t == 60) {
            command(mc, "item replace entity @e[type=zombie] weapon.mainhand with minecraft:iron_sword");
        }
        // keep looking at the nearest monster, as a player in a fight would
        Mob target = mc.level.getEntitiesOfClass(Monster.class, mc.player.getBoundingBox().inflate(12), Mob::isAlive).stream()
                .min(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(mc.player))).orElse(null);
        if (target != null && t > 60) {
            var d = target.getEyePosition().subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
        }
        // mode 0: the player fights back with directional attacks (real input: attack key held, mouse moved),
        // filmed from behind in third person
        if (mode == 0 && t >= 80 && t < 250) {
            int k = (t - 80) % 32;
            if (k == 0) {
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                KeyMapping.click(mc.options.keyAttack.getKey());
                KeyMapping.set(mc.options.keyAttack.getKey(), true);
            }
            if (k > 1 && k <= 8) {
                double dir = ((t - 80) / 32) % 2 == 0 ? 9.0 : -9.0;
                mc.mouseHandler.accumulatedDX += ((t - 80) / 32) % 3 == 2 ? 0.0 : dir;
                mc.mouseHandler.accumulatedDY += ((t - 80) / 32) % 3 == 2 ? 9.0 : 0.0;
            }
            if (k == 10) {
                KeyMapping.set(mc.options.keyAttack.getKey(), false);
            }
            if (k >= 8 && k <= 14 && (t - 80) / 32 < 3) {
                Screenshot.grab(mc.gameDirectory, "fight_3p_" + ((t - 80) / 32) + "_" + k + ".png", mc.getMainRenderTarget(), m -> { });
            }
        }
        if (t == 250) {
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        }
        if (t == 260) {
            mode = 1;
            log("--- holding the guard");
            KeyMapping.set(mc.options.keyUse.getKey(), true);
        }
        if (t == 460) {
            mode = 2;
            log("--- raising the guard only when the zombie's swing is released (reaction)");
            KeyMapping.set(mc.options.keyUse.getKey(), false);
        }
        if (mode == 2 && target != null) {
            ClientAttackController.Anim anim = ClientAttackController.anim(target);
            if (anim != null && anim.release >= 0 && anim.release != lastRelease) {
                lastRelease = anim.release;
                KeyMapping.set(mc.options.keyUse.getKey(), true);
                guardTimer = 12;
            }
            if (guardTimer > 0 && --guardTimer == 0) {
                KeyMapping.set(mc.options.keyUse.getKey(), false); // lower it again so the next raise is a fresh one
            }
        }
        if (target != null && shots < 6) {
            ClientAttackController.Anim anim = ClientAttackController.anim(target);
            var phase = ClientAttackController.phase(anim, net.realisticdismemberment.client.combat.AnimClock.now());
            if ((phase == ClientAttackController.Phase.WINDUP && shots % 2 == 0) || (phase == ClientAttackController.Phase.ACTIVE && shots % 2 == 1)) {
                String file = "mobfight_" + shots + "_" + phase.name().toLowerCase() + ".png";
                Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), m -> { });
                shots++;
            }
        }
        if (t == 660) {
            mode = 3;
            KeyMapping.set(mc.options.keyUse.getKey(), false);
            log("--- a skeleton with a sword");
            command(mc, "kill @e[type=zombie]");
            command(mc, "summon skeleton 0.5 -60 6.5 {Silent:1b,PersistenceRequired:1b,ArmorItems:[{},{},{},{id:\"minecraft:leather_helmet\",count:1}]}");
        }
        if (t == 665) {
            // as the mod arms a skeleton at spawn: a sword instead of the bow, and its AI switched to melee
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> server.overworld().getEntities(net.minecraft.world.entity.EntityType.SKELETON, s -> s.isAlive()).forEach(s -> {
                s.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_SWORD));
                s.reassessWeaponGoal();
                s.setTarget(server.getPlayerList().getPlayers().get(0));
            }));
        }
        if (t == 760) {
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> server.overworld().getEntities(net.minecraft.world.entity.EntityType.SKELETON, e -> e.isAlive()).forEach(e ->
                    log("skeleton holds " + e.getMainHandItem() + ", target " + e.getTarget() + ", directional " + MobAttackController.eligible(e)
                            + ", distance " + String.format("%.1f", e.distanceTo(server.getPlayerList().getPlayers().get(0))))));
        }
        if (t == 860) {
            int[] stats = MobAttackController.STATS;
            log(String.format("mob blows started %d, blade hits %d, stopped %d", stats[0], stats[1], stats[2]));
            REPORT.forEach(line -> RealisticDismemberment.LOGGER.info("MOB-FIGHT-SUMMARY {}", line));
            mc.stop();
        }
    }
}
