package net.realisticdismemberment.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.client.combat.ClientAttackController;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.server.ServerAttackController;

/**
 * Real client check of directional combat input ({@code -PvisualMode=combat}). Everything goes through the game's own
 * input paths: the attack key is pressed and held through {@link KeyMapping}, mouse movement is fed as raw counts into
 * the {@link net.minecraft.client.MouseHandler} (which turns the camera and fires the turn event the gesture tracker
 * listens to), the scroll wheel through the scrolling event. Each case logs the direction the client released, the
 * camera turn during the wind-up, and the parts the integrated server's blade actually hit.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class CombatInputCheck {
    private static final boolean ENABLED = "combat".equals(System.getProperty("realisticdismemberment.visualcheck"));

    /** One attack: aim at a part, hold for {@code holdTicks}, move the mouse {@code dx, dy} raw counts per tick. */
    private record Case(String name, BodyPart aim, AttackDirection expected, double dx, double dy, double sensitivity, boolean scroll,
                        String screenshot) {}

    private static final List<Case> CASES = new ArrayList<>();

    static {
        double s = 0.5; // default game sensitivity
        CASES.add(new Case("right-to-left at left leg", BodyPart.LEFT_LEG, AttackDirection.RIGHT_TO_LEFT, -9, 0, s, false, "combat_r2l"));
        CASES.add(new Case("left-to-right at right leg", BodyPart.RIGHT_LEG, AttackDirection.LEFT_TO_RIGHT, 9, 0, s, false, "combat_l2r"));
        CASES.add(new Case("overhead at head", BodyPart.HEAD, AttackDirection.OVERHEAD, 0, 9, s, false, "combat_overhead"));
        CASES.add(new Case("uppercut at torso", BodyPart.TORSO, AttackDirection.UPPERCUT, 0, -9, s, false, null));
        CASES.add(new Case("diagonal down-right at left arm", BodyPart.LEFT_FOREARM, AttackDirection.DIAGONAL_DOWN_RIGHT, 7, 7, s, false, "combat_diag"));
        CASES.add(new Case("diagonal down-left at right arm", BodyPart.RIGHT_FOREARM, AttackDirection.DIAGONAL_DOWN_LEFT, -7, 7, s, false, null));
        CASES.add(new Case("diagonal up-right at torso", BodyPart.TORSO, AttackDirection.DIAGONAL_UP_RIGHT, 7, -7, s, false, null));
        CASES.add(new Case("diagonal up-left at torso", BodyPart.TORSO, AttackDirection.DIAGONAL_UP_LEFT, -7, -7, s, false, null));
        CASES.add(new Case("thrust at torso", BodyPart.TORSO, AttackDirection.STAB, 0, 0, s, true, "combat_stab"));
        // sensitivity and DPI: the same gesture at another camera sensitivity, and a low/high resolution mouse
        CASES.add(new Case("overhead, game sensitivity 0.1", BodyPart.HEAD, AttackDirection.OVERHEAD, 0, 9, 0.1, false, null));
        CASES.add(new Case("overhead, game sensitivity 1.0", BodyPart.HEAD, AttackDirection.OVERHEAD, 0, 9, 1.0, false, null));
        CASES.add(new Case("left-to-right, 400 dpi mouse (few counts)", BodyPart.RIGHT_LEG, AttackDirection.LEFT_TO_RIGHT, 3, 0, s, false, null));
        CASES.add(new Case("left-to-right, 3200 dpi mouse (many counts)", BodyPart.RIGHT_LEG, AttackDirection.LEFT_TO_RIGHT, 24, 0, s, false, null));
        CASES.add(new Case("no gesture: default direction", BodyPart.TORSO, AttackDirection.LEFT_TO_RIGHT, 0, 0, s, false, null));
        // third person (camera in front of the player) to see the arm and weapon follow the path
        CASES.add(new Case("third person: overhead", BodyPart.HEAD, AttackDirection.OVERHEAD, 0, 9, s, false, "combat_3p_overhead"));
        CASES.add(new Case("third person: right-to-left", BodyPart.TORSO, AttackDirection.RIGHT_TO_LEFT, -9, 0, s, false, "combat_3p_r2l"));
    }

    private static int ticks;
    private static int index = -1;
    private static int phaseTick;
    private static float yawBefore;
    private static float pitchBefore;
    private static int resultsBefore;
    private static int passed;
    private static final List<String> REPORT = new ArrayList<>();

    private CombatInputCheck() {}

    private static void server(Minecraft mc, String command) {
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

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        ticks++;
        if (ticks == 40) {
            for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set noon", "weather clear 100000",
                    "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 0", "item replace entity @s weapon.mainhand with minecraft:netherite_sword",
                    "gamemode survival"}) {
                server(mc, c);
            }
        }
        if (ticks < 80) {
            return;
        }
        if (index < 0 || phaseTick > 70) {
            if (index >= 0) {
                finishCase(mc);
            }
            index++;
            phaseTick = 0;
            if (index >= CASES.size()) {
                RealisticDismemberment.LOGGER.info("COMBAT-CHECK done: {}/{} cases as expected", passed, CASES.size());
                REPORT.forEach(line -> RealisticDismemberment.LOGGER.info("COMBAT-CHECK {}", line));
                mc.stop();
                index = Integer.MAX_VALUE / 2;
                return;
            }
            Case c = CASES.get(index);
            server(mc, "kill @e[type=zombie]");
            server(mc, "summon zombie 0.5 -60 2.7 {NoAI:1b,Silent:1b,Rotation:[180f,0f],Tags:[\"cc\"],ArmorItems:[{},{},{},{id:\"leather_helmet\",count:1}],"
                    + "attributes:[{id:\"minecraft:generic.max_health\",base:1000.0d},{id:\"minecraft:generic.knockback_resistance\",base:1.0d}],Health:1000f}");
            mc.options.sensitivity().set(c.sensitivity());
            mc.options.setCameraType(c.name().startsWith("third person") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
        }
        Case c = CASES.get(index);
        phaseTick++;
        LivingEntity zombie = mc.level.getEntitiesOfClass(LivingEntity.class, mc.player.getBoundingBox().inflate(6),
                e -> e.getTags().contains("cc") || e.getType() == net.minecraft.world.entity.EntityType.ZOMBIE).stream().findFirst().orElse(null);
        if (phaseTick == 15 && zombie != null) {
            // look at the aimed part (as a player would)
            var aim = AimTargets.zone(zombie, c.aim());
            float[] rotation = net.realisticdismemberment.combat.direction.AimFrame.rotation(aim.subtract(mc.player.getEyePosition()));
            mc.player.setYRot(rotation[0]);
            mc.player.setXRot(rotation[1]);
        }
        if (phaseTick == 20) {
            resultsBefore = ClientAttackController.resultCount();
            KeyMapping.click(mc.options.keyAttack.getKey());
            KeyMapping.set(mc.options.keyAttack.getKey(), true);
            yawBefore = mc.player.getYRot();
            pitchBefore = mc.player.getXRot();
        }
        if (phaseTick > 21 && phaseTick <= 29) {
            // raw mouse counts, as the window callback would accumulate them
            mc.mouseHandler.accumulatedDX += c.dx();
            mc.mouseHandler.accumulatedDY += c.dy();
            if (c.scroll() && phaseTick == 24) {
                NeoForge.EVENT_BUS.post(new InputEvent.MouseScrollingEvent(-1.0, 0.0, false, false, false, mc.mouseHandler.xpos(), mc.mouseHandler.ypos()));
            }
        }
        if (phaseTick == 26 && c.screenshot() != null) {
            shot(mc, c.screenshot() + "_windup.png");
        }
        if (phaseTick == 32) {
            float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - yawBefore)) + Math.abs(mc.player.getXRot() - pitchBefore);
            REPORT.add(String.format("%-45s camera turned %.2f deg during the wind-up", c.name(), turned));
            KeyMapping.set(mc.options.keyAttack.getKey(), false);
        }
        if (phaseTick >= 33 && phaseTick <= 36 && c.screenshot() != null) {
            shot(mc, c.screenshot() + "_active" + (phaseTick - 32) + ".png");
        }
        if (phaseTick == 60 && c.screenshot() != null && !c.name().startsWith("third person")) {
            // the wound the blow left, seen from the front
            shot(mc, c.screenshot() + "_wound.png");
        }
    }

    private static void finishCase(Minecraft mc) {
        Case c = CASES.get(index);
        ClientAttackController.Anim anim = ClientAttackController.local();
        var result = ClientAttackController.lastResult();
        boolean gotResult = ClientAttackController.resultCount() > resultsBefore;
        ServerPlayer serverPlayer = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
        String detail = serverPlayer == null ? "?" : ServerAttackController.lastDetail(serverPlayer);
        String released = detail.replaceAll("^.*?dir=([A-Z_]+).*$", "$1");
        java.util.Set<BodyPart> parts = new java.util.TreeSet<>();
        if (serverPlayer != null) {
            ServerAttackController.lastParts(serverPlayer).values().forEach(parts::addAll);
        }
        boolean ok = gotResult && result != null && result.accepted() && released.equals(c.expected().name()) && !parts.isEmpty();
        if (ok) {
            passed++;
        }
        REPORT.add(String.format("%-45s expected %-20s released %-20s hit %s %s", c.name(), c.expected(), released, parts, ok ? "OK" : "FAILED (" + detail + ")"));
    }

    private static void shot(Minecraft mc, String file) {
        Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), m -> RealisticDismemberment.LOGGER.info("COMBAT-CHECK screenshot {}", file));
    }

    /** Zone centres for the zombie layout. */
    static final class AimTargets {
        static net.minecraft.world.phys.Vec3 zone(LivingEntity zombie, BodyPart part) {
            return net.realisticdismemberment.hit.BodyFrame.of(zombie, net.realisticdismemberment.bodypart.BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(part);
        }
    }
}
