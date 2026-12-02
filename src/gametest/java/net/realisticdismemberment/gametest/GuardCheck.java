package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.client.combat.ClientGuard;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;

/**
 * Real client check of the guard ({@code -PvisualMode=guard}): the use key is held through {@link KeyMapping} to raise
 * the guard, a sword zombie on the integrated server strikes the player (late guard: block; fresh guard: parry; no
 * stamina: guard break), the zombie raises its own guard, and the third-person pose is shown. Screenshots show the
 * first-person guard, the stamina bar and the effects.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class GuardCheck {
    private static final boolean ENABLED = "guard".equals(System.getProperty("realisticdismemberment.visualcheck"));
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Integer> OUTCOMES = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static int ticks;
    private static boolean listening;

    private GuardCheck() {}

    private static void command(Minecraft mc, String command) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> {
            var source = server.createCommandSourceStack().withPermission(4);
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            source = source.withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
            server.getCommands().performPrefixedCommand(source, command);
        });
    }

    /** Runs on the server thread with the server's player and the zombie. */
    private static void server(Minecraft mc, java.util.function.BiConsumer<ServerPlayer, Zombie> task) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            Zombie zombie = player.serverLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(8), z -> z.isAlive() && z.getTags().contains("guard")).stream().findFirst().orElse(null);
            if (zombie != null) {
                task.accept(player, zombie);
            }
        });
    }

    private static void log(String line) {
        REPORT.add(line);
    }

    private static void shot(Minecraft mc, String file) {
        Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), m -> RealisticDismemberment.LOGGER.info("GUARD-CHECK screenshot {}", file));
    }

    private static void useKey(Minecraft mc, boolean down) {
        KeyMapping.set(mc.options.keyUse.getKey(), down);
    }

    private static void strike(Minecraft mc, String label) {
        int before = OUTCOMES.size();
        server(mc, (player, zombie) -> {
            float health = player.getHealth();
            float stamina = Guard.stamina(player);
            player.invulnerableTime = 0;
            // an instant blow (an armed zombie would wind up a directional swing: that is MobFightCheck's job)
            var sword = zombie.getMainHandItem();
            zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
            zombie.doHurtTarget(player);
            zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword);
            String outcome = OUTCOMES.size() > before ? switch (OUTCOMES.get(OUTCOMES.size() - 1)) {
                case GuardEffectPayload.BLOCK -> "BLOCK";
                case GuardEffectPayload.PARRY -> "PARRY";
                default -> "GUARD BREAK";
            } : "not guarded";
            log("  zombie " + zombie.getId() + " holds " + zombie.getMainHandItem() + " count zombies " + player.serverLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(30)).size());
            log(String.format("%s: %s | health %.1f -> %.1f | stamina %.1f -> %.1f | zombie staggered %s | player staggered %s | guard broken %s",
                    label, outcome, health, player.getHealth(), stamina, Guard.stamina(player), CombatStates.has(zombie, CombatState.STAGGER),
                    CombatStates.has(player, CombatState.STAGGER), Guard.guardBroken(player)));
        });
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
                if (!defender.level().isClientSide) {
                    OUTCOMES.add(kind);
                }
            });
        }
        ticks++;
        int t = ticks;
        if (t == 40) {
            for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set noon", "weather clear 100000",
                    "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 0", "item replace entity @s weapon.mainhand with minecraft:iron_sword",
                    "gamemode survival", "effect give @s resistance infinite 2 true", "effect give @s regeneration infinite 2 true"}) {
                command(mc, c);
            }
        }
        if (t == 50) {
            command(mc, "kill @e[type=!player]"); // entities of chunks loaded after the first kill
            command(mc, "summon zombie 0.5 -60 2.8 {NoAI:1b,Tags:[\"guard\"],Silent:1b,Rotation:[180f,0f],HandItems:[{id:\"iron_sword\",count:1},{}],"
                            + "ArmorItems:[{},{},{},{id:\"leather_helmet\",count:1}],attributes:[{id:\"minecraft:generic.max_health\",base:600.0d}],Health:600f}");
        }
        if (t == 55) {
            command(mc, "item replace entity @e[type=zombie] weapon.mainhand with minecraft:iron_sword");
        }
        if (t == 65) {
            mc.player.setXRot(12.0F);
            server(mc, (player, zombie) -> {
                log("zombie holds " + zombie.getMainHandItem() + ", guard refusal: " + Guard.guardRefusal(zombie) + " stagger " + CombatStates.has(zombie, CombatState.STAGGER)
                        + " knockdown " + CombatStates.has(zombie, CombatState.KNOCKDOWN) + " crawling " + CombatStates.has(zombie, CombatState.CRAWLING)
                        + " active " + Guard.active());
            });
        }
        if (t >= 178 && t <= 194) {
            boolean client = ClientGuard.isBlocking(mc.player);
            boolean key = mc.options.keyUse.isDown();
            log("t=" + t + " client busy " + net.realisticdismemberment.client.combat.ClientAttackController.busy() + " hit " + (mc.hitResult == null ? null : mc.hitResult.getType())
                    + " directional " + net.realisticdismemberment.client.combat.ClientAttackController.directionalWanted(mc.player) + " screen " + mc.screen);
            server(mc, (player, zombie) -> log("t=" + t + " key " + key + " client " + client + " server " + Guard.isBlocking(player)
                    + " stamina " + Guard.stamina(player) + " refusal " + Guard.guardRefusal(player)));
        }
        // 1. guard raised with the use key: first-person pose and stamina bar
        if (t == 80) {
            useKey(mc, true);
        }
        if (t == 92) {
            boolean client = ClientGuard.isBlocking(mc.player);
            server(mc, (player, zombie) -> log("use key held: server guard " + Guard.isBlocking(player) + ", client guard " + client));
            shot(mc, "guard_fp.png");
        }
        // 2. struck long after raising the guard: a block
        if (t == 100) {
            strike(mc, "blow on a held guard");
        }
        if (t == 102) {
            shot(mc, "guard_block.png");
        }
        if (t == 110) {
            useKey(mc, false);
        }
        // 3. guard raised just as the blow comes: a parry
        if (t == 140) {
            useKey(mc, true);
        }
        if (t == 142) {
            strike(mc, "blow right after raising the guard");
        }
        if (t == 144) {
            shot(mc, "guard_parry.png");
        }
        if (t == 150) {
            useKey(mc, false);
        }
        // 4. no stamina left: the guard breaks
        if (t == 180) {
            server(mc, (player, zombie) -> Guard.setStamina(player, 0.5F));
            useKey(mc, true);
        }
        if (t == 192) {
            strike(mc, "blow with no stamina");
        }
        if (t == 194) {
            shot(mc, "guard_break.png");
        }
        if (t == 200) {
            boolean client = ClientGuard.isBlocking(mc.player);
            server(mc, (player, zombie) -> log("after the break, key still held: server guard " + Guard.isBlocking(player) + ", client guard " + client));
            useKey(mc, false);
        }
        // 5. the zombie raises its guard (seen from the front)
        if (t == 240) {
            server(mc, (player, zombie) -> log("zombie raises guard: " + Guard.setBlocking(zombie, true) + " (" + Guard.guardRefusal(zombie) + ", id " + zombie.getId() + " holds " + zombie.getMainHandItem()
                    + ", stagger " + CombatStates.has(zombie, CombatState.STAGGER) + ", knockdown " + CombatStates.has(zombie, CombatState.KNOCKDOWN) + ")"));
        }
        if (t == 250) {
            Zombie z = mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(8), Zombie::isAlive).stream().findFirst().orElse(null);
            log("client sees the zombie guarding: " + (z != null && ClientGuard.isBlocking(z)));
            mc.player.setXRot(0.0F);
            shot(mc, "guard_mob.png");
        }
        // 6. the player's own guard in third person
        if (t == 300) {
            server(mc, (player, zombie) -> {
                Guard.setBlocking(zombie, false);
                Guard.setStamina(player, 20.0F);
                zombie.discard();
            });
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            useKey(mc, true);
        }
        if (t == 312) {
            shot(mc, "guard_3p.png");
        }
        if (t == 320) {
            useKey(mc, false);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        // 7. the stance key: neutral -> offensive -> defensive, decided by the server, shown on the HUD
        if (t == 325 || t == 345) {
            KeyMapping.click(net.realisticdismemberment.client.combat.ClientGuard.STANCE_KEY.getKey());
        }
        if (t == 335 || t == 355) {
            var clientStance = ClientGuard.stance(mc.player);
            MinecraftServer srv = mc.getSingleplayerServer();
            srv.execute(() -> log("stance key pressed: server " + Guard.stance(srv.getPlayerList().getPlayers().get(0)) + ", client " + clientStance));
        }
        if (t == 356) {
            shot(mc, "stance_hud.png");
        }
        if (t == 370) {
            REPORT.forEach(line -> RealisticDismemberment.LOGGER.info("GUARD-CHECK {}", line));
            RealisticDismemberment.LOGGER.info("GUARD-CHECK done");
            mc.stop();
        }
    }
}
