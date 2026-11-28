package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.BodyPartHitEvent;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;

/**
 * Real client check of the Epic Fight pipeline ({@code -PvisualMode=efcombat}, Epic Fight installed): the player is put
 * in Epic Fight's battle mode and attacks a zombie by pressing the attack key, so Epic Fight plays its own attack
 * animations and decides the hits. Each case aims at a body part first. The integrated server logs every located hit
 * (which provider, desired and actual part, the parts the collider crossed) and, for the last case, keeps striking the
 * place of an arm that is already cut off to show it is not cut again.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class EpicFightCombatCheck {
    private static final boolean ENABLED = "efcombat".equals(System.getProperty("realisticdismemberment.visualcheck"));

    private record Case(String name, BodyPart aim, int clicks, boolean preCutLeftForearm, String shot) {}

    private static final List<Case> CASES = List.of(
            new Case("aim head", BodyPart.HEAD, 3, false, "ef_head"),
            new Case("aim right leg", BodyPart.RIGHT_LEG, 3, false, "ef_leg"),
            new Case("aim left forearm", BodyPart.LEFT_FOREARM, 3, false, "ef_arm"),
            new Case("aim torso", BodyPart.TORSO, 3, false, null),
            new Case("left forearm already cut: strike its place", BodyPart.LEFT_ARM, 8, true, "ef_stump"));

    private static int ticks;
    private static int index = -1;
    private static int phaseTick;
    private static boolean listening;
    private static final List<String> HITS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int piecesAtCaseStart;

    private EpicFightCombatCheck() {}

    private static void server(Minecraft mc, Runnable task) {
        mc.getSingleplayerServer().execute(task);
    }

    private static void command(Minecraft mc, String command) {
        MinecraftServer server = mc.getSingleplayerServer();
        java.util.UUID id = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            var source = server.createCommandSourceStack().withPermission(4);
            if (player != null) {
                source = source.withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
            }
            server.getCommands().performPrefixedCommand(source, command);
        });
    }

    private static Zombie serverZombie(Minecraft mc) {
        var level = mc.getSingleplayerServer().overworld();
        return level.getEntitiesOfClass(Zombie.class, new net.minecraft.world.phys.AABB(-10, -70, -10, 10, -50, 10)).stream().findFirst().orElse(null);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((BodyPartHitEvent e) -> {
                if (e.getEntity().level().isClientSide) {
                    return;
                }
                var decision = net.realisticdismemberment.integration.epicfight.EpicFightHitProvider.lastDecision();
                HITS.add(String.format("source=%s part=%s type=%s force=%.2f | %s", e.getHit().source(), e.getHit().part(), e.getHit().type(), e.getHit().force(),
                        decision == null ? "-" : "desired=" + decision.desired() + " crossed=" + decision.crossed() + " animation=" + decision.animation()
                                + " pairs=" + decision.colliderPairs() + (decision.nearestFallback() ? " NEAREST-ZONE" : "")));
            });
        }
        ticks++;
        if (ticks == 40) {
            for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set midnight", "weather clear 100000",
                    "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 0", "item replace entity @s weapon.mainhand with minecraft:netherite_sword",
                    "gamemode survival", "effect give @s night_vision infinite 0 true"}) {
                command(mc, c);
            }
            server(mc, () -> EpicFightTestSupport.battleMode(mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID())));
        }
        if (ticks < 90) {
            return;
        }
        if (index < 0 || phaseTick > 30 + CASES.get(index).clicks() * 14) {
            if (index >= 0) {
                finish(mc);
            }
            index++;
            phaseTick = 0;
            HITS.clear();
            if (index >= CASES.size()) {
                REPORT.forEach(line -> RealisticDismemberment.LOGGER.info("EF-CHECK {}", line));
                RealisticDismemberment.LOGGER.info("EF-CHECK done");
                mc.stop();
                index = Integer.MAX_VALUE / 2;
                return;
            }
            Case c = CASES.get(index);
            command(mc, "kill @e[type=zombie]");
            command(mc, "summon zombie 0.5 -60 2.6 {NoAI:1b,Silent:1b,Rotation:[180f,0f],ArmorItems:[{},{},{},{id:\"leather_helmet\",count:1}],"
                    + "attributes:[{id:\"minecraft:generic.max_health\",base:600.0d},{id:\"minecraft:generic.knockback_resistance\",base:1.0d}],Health:600f}");
            command(mc, "tp @s 0.5 -60 0.5 0 0"); // Epic Fight's attack animations move the player (root motion)
            if (c.preCutLeftForearm()) {
                command(mc, "dismemberment sever @e[type=zombie,limit=1] left_forearm");
            }
        }
        Case c = CASES.get(index);
        phaseTick++;
        LivingEntity zombie = mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(6)).stream().findFirst().orElse(null);
        boolean aimNow = phaseTick == 12;
        for (int k = 0; k < c.clicks(); k++) {
            aimNow |= phaseTick == 18 + k * 14;
        }
        if (aimNow && zombie != null) {
            var point = CombatInputCheck.AimTargets.zone(zombie, c.aim());
            float[] rotation = net.realisticdismemberment.combat.direction.AimFrame.rotation(point.subtract(mc.player.getEyePosition()));
            mc.player.setYRot(rotation[0]);
            mc.player.setXRot(rotation[1]);
            if (phaseTick == 12) {
                Zombie z = serverZombie(mc);
                piecesAtCaseStart = z == null ? 0 : mc.getSingleplayerServer().overworld().getEntitiesOfClass(DetachedPartEntity.class,
                        z.getBoundingBox().inflate(10), p -> p.sourceEntityId() == z.getId()).size();
            }
        }
        for (int k = 0; k < c.clicks(); k++) {
            if (phaseTick == 20 + k * 14) {
                KeyMapping.click(mc.options.keyAttack.getKey());
            }
        }
        if (c.shot() != null && phaseTick == 20 + 5) {
            shot(mc, c.shot() + "_swing.png");
        }
        if (c.shot() != null && phaseTick == 20 + c.clicks() * 14 + 6) {
            shot(mc, c.shot() + "_after.png");
        }
    }

    private static void finish(Minecraft mc) {
        Case c = CASES.get(index);
        Zombie z = serverZombie(mc);
        String state = "-";
        int pieces = 0;
        if (z != null) {
            BodyState s = BodyStates.get(z);
            StringBuilder sb = new StringBuilder();
            for (BodyPart part : BodyPart.values()) {
                if (s.healthRatio(part) < 1.0F || s.condition(part).ordinal() > 0) {
                    sb.append(part.id()).append('=').append(s.condition(part)).append(' ');
                }
            }
            state = sb.toString().trim() + " | left arm limb " + s.limbStatus(BodyPart.LEFT_ARM);
            pieces = mc.getSingleplayerServer().overworld().getEntitiesOfClass(DetachedPartEntity.class, z.getBoundingBox().inflate(10),
                    p -> p.sourceEntityId() == z.getId()).size();
        }
        ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
        REPORT.add("== " + c.name() + " (" + HITS.size() + " located hits) state: " + state + " | detached pieces " + piecesAtCaseStart + " -> " + pieces
                + " | aim reports refused " + net.realisticdismemberment.combat.aim.AimRegistry.refused(sp) + " (" + net.realisticdismemberment.combat.aim.AimRegistry.lastRefusal(sp) + ")");
        HITS.forEach(h -> REPORT.add("   " + h));
    }

    private static void shot(Minecraft mc, String file) {
        Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), m -> RealisticDismemberment.LOGGER.info("EF-CHECK screenshot {}", file));
    }
}
