package net.realisticdismemberment.gametest;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Development-only scripted scene for checking the client rendering headlessly (Xvfb). Enabled with the system
 * property {@code realisticdismemberment.visualcheck}; it sets up creatures with different injuries in front of
 * the player through server commands, takes screenshots and quits.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class VisualCheck {
    private static final boolean ENABLED = System.getProperty("realisticdismemberment.visualcheck") != null;
    private static int ticks;

    private record Step(int tick, List<String> commands, String screenshot) {}

    private static final boolean GALLERY = "gallery".equals(System.getProperty("realisticdismemberment.visualcheck"));
    private static final String[] GALLERY_MOBS = {"zombie", "skeleton", "husk", "drowned", "villager", "pillager", "vindicator", "witch"};
    private static final String[] GALLERY_PARTS = {"none", "neck", "right_arm", "right_forearm", "left_arm", "left_forearm",
            "right_thigh", "right_leg", "left_thigh", "left_leg"};

    /** One row per creature type: the same creature ten times, each missing a different part. */
    private static List<Step> gallery() {
        List<Step> steps = new java.util.ArrayList<>();
        steps.add(new Step(40, List.of("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "gamerule doWeatherCycle false",
                "time set midnight", "weather clear 100000", "effect give @s night_vision infinite 0 true", "kill @e[type=!player]",
                "tp @s 0.5 -56.5 -4.5 0 22"), null));
        int t = 100;
        for (String mob : GALLERY_MOBS) {
            // two rows per creature: turned to show its right side, then its left side
            for (int view = 0; view < 2; view++) {
                float yaw = view == 0 ? 120.0F : 240.0F;
                List<String> summon = new java.util.ArrayList<>();
                summon.add("execute as @e[type=!player] run tp @s ~ -500 ~");
                for (int i = 0; i < GALLERY_PARTS.length; i++) {
                    double x = -6.75 + i * 1.5;
                    summon.add("summon " + mob + " " + x + " -60 5.5 {NoAI:1b,Silent:1b,Rotation:[" + yaw + "f,0f],Tags:[\"g" + i + "\"]}");
                }
                steps.add(new Step(t, summon, null));
                List<String> cuts = new java.util.ArrayList<>();
                for (int i = 1; i < GALLERY_PARTS.length; i++) {
                    cuts.add("dismemberment sever @e[tag=g" + i + ",limit=1] " + GALLERY_PARTS[i]);
                }
                steps.add(new Step(t + 8, cuts, null));
                steps.add(new Step(t + 18, List.of(), "gallery_" + mob + (view == 0 ? "_right" : "_left") + ".png"));
                t += 30;
            }
        }
        return steps;
    }

    private static final boolean CORE = "core".equals(System.getProperty("realisticdismemberment.visualcheck"));

    private static String arrow(double x, double y, double z, double vx, double vz) {
        return "summon arrow " + x + " " + y + " " + z + " {NoGravity:1b,Motion:[" + vx + "d,0d," + vz + "d]}";
    }

    /** Stuck arrows on tough zombies, then a decapitation whose separation is slowed down so it can be photographed. */
    private static List<Step> core() {
        String tough = ",attributes:[{id:\"minecraft:generic.max_health\",base:500.0d},{id:\"minecraft:generic.knockback_resistance\",base:1.0d}],Health:500f";
        List<Step> steps = new java.util.ArrayList<>();
        steps.add(new Step(40, List.of("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "gamerule doWeatherCycle false",
                "time set midnight", "weather clear 100000", "effect give @s night_vision infinite 0 true", "kill @e[type=!player]",
                "tp @s 0.5 -59 1.0 0 12"), null));
        steps.add(new Step(60, List.of(
                "summon zombie -2.0 -60 5.5 {NoAI:1b,Silent:1b,Rotation:[180f,0f],Tags:[\"c1\"]" + tough + "}",
                "summon zombie 0.5 -60 5.5 {NoAI:1b,Silent:1b,Rotation:[180f,0f],Tags:[\"c2\"]" + tough + "}",
                "summon zombie 3.0 -60 5.5 {NoAI:1b,Silent:1b,Rotation:[180f,0f],Tags:[\"c3\"]}"), null));
        // zombie 1: torso twice, head, right thigh (from the front, slow enough to lodge)
        steps.add(new Step(70, List.of(arrow(-2.15, -59.1, 3.0, 0, 0.9), arrow(-1.8, -58.95, 3.0, 0, 0.9),
                arrow(-2.0, -58.25, 3.0, 0, 0.9), arrow(-1.85, -59.55, 3.0, 0, 0.9)), null));
        // zombie 2: its outstretched left arm, from the side
        steps.add(new Step(72, List.of(arrow(-0.9, -58.7, 4.95, 0.9, 0)), null));
        steps.add(new Step(110, List.of("dismemberment status @e[tag=c1,limit=1]", "dismemberment status @e[tag=c2,limit=1]"), "core_stuck_arrows.png"));
        steps.add(new Step(115, List.of("tp @s -0.6 -59 3.2 -30 18"), null));
        steps.add(new Step(140, List.of(), "core_stuck_close.png"));
        steps.add(new Step(145, List.of("tp @s 3.0 -59 3.0 0 15"), null));
        steps.add(new Step(170, List.of("dismemberment sever @e[tag=c3,limit=1] neck"), null));
        steps.add(new Step(175, List.of(), "core_decap_1.png"));
        steps.add(new Step(181, List.of(), "core_decap_2.png"));
        steps.add(new Step(187, List.of(), "core_decap_3.png"));
        steps.add(new Step(200, List.of(), "core_decap_4.png"));
        steps.add(new Step(240, List.of(), "core_decap_5.png"));
        return steps;
    }

    private static final boolean COMBAT = "combat".equals(System.getProperty("realisticdismemberment.visualcheck"))
            || "efcombat".equals(System.getProperty("realisticdismemberment.visualcheck"))
            || "guard".equals(System.getProperty("realisticdismemberment.visualcheck"))
            || "anim".equals(System.getProperty("realisticdismemberment.visualcheck"))
            || "mobfight".equals(System.getProperty("realisticdismemberment.visualcheck"))
            || "soak".equals(System.getProperty("realisticdismemberment.visualcheck"));

    private static final List<Step> SCRIPT = COMBAT ? List.of() : GALLERY ? gallery() : CORE ? core() : List.of(
            new Step(40, List.of(
                    "gamerule doDaylightCycle false", "gamerule doMobSpawning false", "gamerule doWeatherCycle false",
                    "time set noon", "weather rain", "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 12"), null),
            new Step(60, List.of(
                    "summon zombie -2.5 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd1\"],HandItems:[{id:\"iron_sword\",count:1},{}]}",
                    "summon skeleton -0.8 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd2\"],HandItems:[{id:\"bow\",count:1},{}]}",
                    "summon pillager 0.9 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd3\"]}",
                    "summon zombie 2.8 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd4\"]}",
                    "summon villager 0.5 -60 8.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd5\"]}",
                    "summon husk -3.5 -60 8.5 {NoAI:1b,Rotation:[150f,0f],Tags:[\"rd6\"]}"), null),
            new Step(70, List.of(
                    "dismemberment sever @e[tag=rd1,limit=1] right_forearm",
                    "dismemberment sever @e[tag=rd2,limit=1] left_arm",
                    "dismemberment sever @e[tag=rd3,limit=1] right_arm",
                    "dismemberment sever @e[tag=rd4,limit=1] right_thigh",
                    "dismemberment sever @e[tag=rd4,limit=1] left_leg",
                    "dismemberment sever @e[tag=rd6,limit=1] left_forearm",
                    "damage @e[tag=rd5,limit=1] 3 minecraft:player_attack by @s"), null),
            new Step(150, List.of(), "rd_front.png"),
            new Step(155, List.of("tp @s -3.5 -59 1.5 -35 25"), null),
            new Step(185, List.of(), "rd_close.png"),
            new Step(190, List.of("dismemberment sever @e[tag=rd5,limit=1] neck", "tp @s 4.5 -59 3 70 28"), null),
            new Step(215, List.of(), "rd_decapitation.png"),
            new Step(330, List.of(), "rd_parts_resting.png"));

    private VisualCheck() {}

    /** Every part named by a creature's model mapping must exist in that creature's model. */
    private static void auditMappings(Minecraft mc) {
        for (String mob : GALLERY_MOBS) {
            var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(mob));
            var renderer = mc.getEntityRenderDispatcher().renderers.get(type);
            if (!(renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> living)) {
                RealisticDismemberment.LOGGER.error("Mapping audit {}: no living renderer", mob);
                continue;
            }
            var resolved = net.realisticdismemberment.client.render.ClientModelMappings.resolve(living.getModel());
            if (resolved == null || resolved.mapping() == null) {
                RealisticDismemberment.LOGGER.error("Mapping audit {}: model {} has no mapping", mob, living.getModel().getClass().getSimpleName());
                continue;
            }
            List<String> missing = new java.util.ArrayList<>();
            int segments = 0;
            for (var entry : resolved.mapping().all().entrySet()) {
                for (var segment : entry.getValue()) {
                    var part = resolved.part(segment.partName());
                    // sleeves, pants and jacket exist only on player models
                    boolean playerOnly = segment.partName().contains("sleeve") || segment.partName().contains("pants") || segment.partName().equals("jacket");
                    if (part == null && !playerOnly) {
                        missing.add(entry.getKey() + ":" + segment.partName());
                    } else if (part != null && (segment.cube() >= resolved.geometry(segment.partName()).size()
                            || segment.cube() >= 0 && resolved.geometry(segment.partName()).get(segment.cube()) == null)) {
                        missing.add(entry.getKey() + ":" + segment.partName() + "#" + segment.cube());
                    }
                    segments++;
                }
            }
            if (missing.isEmpty()) {
                RealisticDismemberment.LOGGER.info("Mapping audit {}: OK ({} with {} segments)", mob, living.getModel().getClass().getSimpleName(), segments);
            } else {
                RealisticDismemberment.LOGGER.error("Mapping audit {}: missing {}", mob, missing);
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        ticks++;
        if (ticks == 30) {
            auditMappings(mc);
            if (CORE) {
                // test harness only: slow the separation so frames between the blow and the head leaving can be captured
                net.realisticdismemberment.config.DismembermentConfig.DECAPITATION_SEPARATION_TICKS.set(20);
            }
        }
        for (Step step : SCRIPT) {
            if (step.tick() == ticks) {
                MinecraftServer server = mc.getSingleplayerServer();
                java.util.UUID id = mc.player.getUUID();
                for (String command : step.commands()) {
                    server.execute(() -> {
                        ServerPlayer player = server.getPlayerList().getPlayer(id);
                        CommandSourceStack source = server.createCommandSourceStack().withPermission(4);
                        if (player != null) {
                            source = source.withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
                        }
                        server.getCommands().performPrefixedCommand(source, command);
                    });
                }
                if (step.screenshot() != null && GALLERY) {
                    for (var entity : mc.getSingleplayerServer().overworld().getAllEntities()) {
                        if (entity instanceof net.minecraft.world.entity.LivingEntity living && !(living instanceof net.minecraft.world.entity.player.Player)
                                && entity.getTags().contains("g1")) {
                            RealisticDismemberment.LOGGER.info("Gallery {} g1 entity {} pos={} alive={} health={} deathTime={} headMissing={}",
                                    step.screenshot(), entity.getType().toShortString(), entity.position(), living.isAlive(), living.getHealth(),
                                    living.deathTime, net.realisticdismemberment.core.BodyStates.get(living).isMissing(net.realisticdismemberment.bodypart.BodyPart.HEAD));
                        }
                    }
                }
                if (step.screenshot() != null && CORE) {
                    for (var entity : mc.level.entitiesForRendering()) {
                        if (entity instanceof net.minecraft.world.entity.LivingEntity living && !(living instanceof net.minecraft.world.entity.player.Player)) {
                            var serverEntity = mc.getSingleplayerServer().overworld().getEntity(living.getUUID());
                            var serverState = serverEntity instanceof net.minecraft.world.entity.LivingEntity l ? net.realisticdismemberment.core.BodyStates.peek(l) : null;
                            var clientState = net.realisticdismemberment.core.BodyStates.peek(living);
                            StringBuilder sb = new StringBuilder();
                            for (var part : net.realisticdismemberment.bodypart.BodyPart.values()) {
                                if (serverState != null && serverState.stuck(part) > 0) {
                                    sb.append(part.id()).append('=').append(serverState.stuck(part))
                                            .append("/client ").append(clientState == null ? 0 : clientState.stuck(part)).append(' ');
                                }
                            }
                            RealisticDismemberment.LOGGER.info("Visual check {} {} at {} stuck arrows: {}", step.screenshot(), living.getTags(), living.position(), sb);
                        }
                    }
                }
                if (step.screenshot() != null) {
                    for (var entity : mc.level.entitiesForRendering()) {
                        if (entity instanceof net.realisticdismemberment.detached.DetachedPartEntity part) {
                            var serverEntity = mc.getSingleplayerServer().overworld().getEntity(part.getUUID());
                            RealisticDismemberment.LOGGER.info("Visual check part {} {} client pos={} v={} ground={} | server pos={}",
                                    part.getId(), part.rootPart(), part.position(), part.getDeltaMovement(), part.onGround(),
                                    serverEntity == null ? "none" : serverEntity.position());
                        }
                    }
                    Screenshot.grab(mc.gameDirectory, step.screenshot(), mc.getMainRenderTarget(),
                            message -> RealisticDismemberment.LOGGER.info("Visual check: {}", message.getString()));
                }
            }
        }
        if (!SCRIPT.isEmpty() && ticks == SCRIPT.get(SCRIPT.size() - 1).tick() + 10) {
            mc.stop();
        }
    }
}
