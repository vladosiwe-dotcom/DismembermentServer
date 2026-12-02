package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.direction.AimFrame;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.direction.DirectionClassifier;
import net.realisticdismemberment.combat.network.AttackReleasePayload;
import net.realisticdismemberment.combat.network.AttackResultPayload;
import net.realisticdismemberment.combat.network.AttackStartPayload;
import net.realisticdismemberment.combat.server.ServerAttackController;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.combat.weapons.WeaponType;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.hit.BodyFrame;

/**
 * Directional combat on the server: a mock player really starts and releases attacks through
 * {@link ServerAttackController} (the same entry points as the network packets); the blade is simulated tick by tick
 * and only what it crosses is damaged.
 */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DirectionalCombatGameTests {
    private static final String ARENA = "arena";
    private static final Map<LivingEntity, AtomicInteger> DAMAGE_EVENTS = new ConcurrentHashMap<>();
    private static final Map<Player, List<AttackResultPayload>> RESULTS = new ConcurrentHashMap<>();
    private static final AtomicInteger IDS = new AtomicInteger(1);
    private static boolean listening;

    private DirectionalCombatGameTests() {}

    /**
     * Directional combat is the mod's own melee path for games without Epic Fight. With Epic Fight installed, Epic Fight
     * owns all melee attacks: the server must refuse every directional attack. Returns true (test done) in that case.
     */
    static boolean epicFightOwns(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            return false;
        }
        listen();
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(IDS.getAndAdd(10))), "with Epic Fight, directional attacks are refused");
        helper.assertTrue(lastRejection(player).contains("epicfight"), "owned by Epic Fight: " + lastRejection(player));
        helper.succeed();
        return true;
    }

    private static void listen() {
        if (!listening) {
            listening = true;
            // only blows from players count (zombies in daylight also take fire damage)
            NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> {
                if (e.getSource().getEntity() instanceof Player) {
                    DAMAGE_EVENTS.computeIfAbsent(e.getEntity(), k -> new AtomicInteger()).incrementAndGet();
                }
            });
            ServerAttackController.addListener((player, result) -> RESULTS.computeIfAbsent(player, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(result));
        }
    }

    /** A tough zombie standing at the far side, facing the player. */
    static Zombie target(GameTestHelper helper, double x) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(x, 2.0, 6.0));
        zombie.setYRot(180.0F);
        zombie.setYBodyRot(180.0F);
        zombie.yBodyRotO = 180.0F;
        zombie.setYHeadRot(180.0F);
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET)); // no burning
        zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
        zombie.setHealth(1000.0F);
        return zombie;
    }

    static Player attacker(GameTestHelper helper, double x, ItemStack weapon) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(x, 2.0, 3.9));
        player.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
        // a mock player is never ticked, so the held weapon's attack damage is applied here as equipping would
        weapon.forEachModifier(net.minecraft.world.entity.EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            var instance = player.getAttribute(attribute);
            if (instance != null) {
                instance.addOrUpdateTransientModifier(modifier);
            }
        });
        return player;
    }

    static Vec3 zone(LivingEntity target, BodyPart part) {
        return BodyFrame.of(target, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(part);
    }

    /**
     * Drives swings tick by tick from one per-test tick handler. (GameTest's per-tick task table must not be added to
     * from inside a running task: a task scheduled from another task can run twice.)
     */
    static final class Driver {
        private final GameTestHelper helper;
        private final List<Runnable> jobs = new java.util.concurrent.CopyOnWriteArrayList<>();

        Driver(GameTestHelper helper) {
            this.helper = helper;
            listen();
            helper.onEachTick(() -> {
                for (Runnable job : this.jobs) {
                    job.run();
                }
            });
        }

        /** Runs {@code task} once after {@code ticks}. */
        void later(int ticks, Runnable task) {
            int[] left = {ticks};
            Runnable[] self = new Runnable[1];
            self[0] = () -> {
                if (--left[0] <= 0) {
                    this.jobs.remove(self[0]);
                    task.run();
                }
            };
            this.jobs.add(self[0]);
        }

        /**
         * Starts an attack aimed at {@code part}, holds the wind-up for {@code holdTicks}, releases it in
         * {@code direction} and steps the swing until the server reports the result.
         */
        void swing(Player player, LivingEntity target, BodyPart part, AttackDirection direction, int holdTicks, Consumer<AttackResultPayload> done) {
            Vec3 aim = zone(target, part);
            float[] rotation = AimFrame.rotation(aim.subtract(player.getEyePosition()));
            player.setYRot(rotation[0]);
            player.setXRot(rotation[1]);
            player.yHeadRot = rotation[0];
            int id = IDS.getAndIncrement();
            this.helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(id)), "start accepted: " + lastRejection(player));
            float[] local = AimFrame.toLocal(target, aim);
            int[] tick = {0};
            Runnable[] self = new Runnable[1];
            self[0] = () -> {
                tick[0]++;
                if (tick[0] == holdTicks) {
                    boolean ok = ServerAttackController.release(player, new AttackReleasePayload(id, direction.ordinal(), holdTicks * 50, target.getId(), local[0], local[1], local[2]));
                    this.helper.assertTrue(ok, "release accepted: " + lastRejection(player));
                } else if (tick[0] > holdTicks) {
                    ServerAttackController.tickPlayer(player);
                    for (AttackResultPayload r : RESULTS.getOrDefault(player, List.of())) {
                        if (r.attackId() == id) {
                            this.jobs.remove(self[0]);
                            done.accept(r);
                            return;
                        }
                    }
                }
            };
            this.jobs.add(self[0]);
        }
    }

    static void swing(GameTestHelper helper, Player player, LivingEntity target, BodyPart part, AttackDirection direction, int holdTicks,
                      Consumer<AttackResultPayload> done) {
        new Driver(helper).swing(player, target, part, direction, holdTicks, done);
    }

    static String lastRejection(Player player) {
        List<AttackResultPayload> list = RESULTS.getOrDefault(player, List.of());
        return list.isEmpty() ? "" : list.get(list.size() - 1).detail();
    }

    static Set<BodyPart> parts(Player player, LivingEntity target) {
        return ServerAttackController.lastParts(player).getOrDefault(target.getId(), Set.of());
    }

    // ------------------------------------------------------------------ gestures

    @GameTest(template = ARENA, timeoutTicks = 10)
    public static void gesturesClassify(GameTestHelper helper) {
        Object[][] cases = {
                {40.0, 0.0, AttackDirection.LEFT_TO_RIGHT}, {-40.0, 0.0, AttackDirection.RIGHT_TO_LEFT},
                {0.0, 40.0, AttackDirection.OVERHEAD}, {0.0, -40.0, AttackDirection.UPPERCUT},
                {30.0, 30.0, AttackDirection.DIAGONAL_DOWN_RIGHT}, {-30.0, 30.0, AttackDirection.DIAGONAL_DOWN_LEFT},
                {30.0, -30.0, AttackDirection.DIAGONAL_UP_RIGHT}, {-30.0, -30.0, AttackDirection.DIAGONAL_UP_LEFT},
                // slightly off-axis movements still pick the nearest of the eight directions
                {40.0, 12.0, AttackDirection.LEFT_TO_RIGHT}, {10.0, 40.0, AttackDirection.OVERHEAD}};
        for (Object[] c : cases) {
            for (double dpi : new double[] {0.25, 1.0, 4.0}) {
                // a different mouse resolution scales the counts, not the direction
                AttackDirection got = DirectionClassifier.classify((double) c[0] * dpi, (double) c[1] * dpi, 5.0);
                helper.assertTrue(got == c[2], "gesture " + c[0] + "," + c[1] + " x" + dpi + " gave " + got + ", expected " + c[2]);
            }
        }
        helper.assertTrue(DirectionClassifier.classify(3.0, 2.0, 5.0) == null, "a tiny wobble is no gesture");
        helper.succeed();
    }

    @GameTest(template = ARENA, timeoutTicks = 10)
    public static void gestureFollowsRecentMovement(GameTestHelper helper) {
        var tracker = new net.realisticdismemberment.client.combat.MouseMotionTracker();
        // an early drift to the left, then a deliberate downward stroke: the recent stroke decides
        tracker.add(-20, 0, 0);
        tracker.add(-10, 0, 50);
        tracker.add(0, 25, 500);
        tracker.add(2, 30, 550);
        helper.assertTrue(tracker.direction(560, 12.0) == AttackDirection.OVERHEAD, "recent stroke wins: " + tracker.direction(560, 12.0));
        // a slow gesture spread over the whole wind-up still counts once it adds up
        tracker.reset();
        for (int i = 0; i < 20; i++) {
            tracker.add(1.0, 0.0, i * 40L);
        }
        helper.assertTrue(tracker.direction(800, 12.0) == AttackDirection.LEFT_TO_RIGHT, "slow gesture: " + tracker.direction(800, 12.0));
        tracker.reset();
        helper.assertTrue(tracker.direction(0, 12.0) == null, "no movement, no direction");
        helper.succeed();
    }

    // ------------------------------------------------------------------ collisions on each zone

    private static void expectPart(GameTestHelper helper, BodyPart aimed, AttackDirection direction, Set<BodyPart> acceptable) {
        Zombie zombie = target(helper, 4.5);
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        swing(helper, player, zombie, aimed, direction, 6, result -> {
            Set<BodyPart> hit = parts(player, zombie);
            RealisticDismemberment.LOGGER.info("Directional {} aimed {}: parts {} | {}", direction, aimed, hit, ServerAttackController.lastDetail(player));
            helper.assertTrue(result.accepted() && result.creatures() == 1, "one creature hit: " + ServerAttackController.lastDetail(player));
            helper.assertTrue(hit.stream().anyMatch(acceptable::contains), "aimed " + aimed + " " + direction + ", blade hit " + hit);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void slashLeftLeg(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.LEFT_LEG, AttackDirection.RIGHT_TO_LEFT, Set.of(BodyPart.LEFT_LEG, BodyPart.LEFT_THIGH));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void slashRightLeg(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.RIGHT_LEG, AttackDirection.LEFT_TO_RIGHT, Set.of(BodyPart.RIGHT_LEG, BodyPart.RIGHT_THIGH));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void slashLeftArm(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.LEFT_FOREARM, AttackDirection.OVERHEAD, Set.of(BodyPart.LEFT_ARM, BodyPart.LEFT_FOREARM));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void slashRightArm(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.RIGHT_FOREARM, AttackDirection.OVERHEAD, Set.of(BodyPart.RIGHT_ARM, BodyPart.RIGHT_FOREARM));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void overheadHead(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.HEAD, AttackDirection.OVERHEAD, Set.of(BodyPart.HEAD));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void slashNeck(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.NECK, AttackDirection.LEFT_TO_RIGHT, Set.of(BodyPart.NECK));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void thrustTorso(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectPart(helper, BodyPart.TORSO, AttackDirection.STAB, Set.of(BodyPart.TORSO));
    }

    /** The aim is an intention: an overhead blow at a leg meets the arms and head on its way down first. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void bladeHitsWhatIsInTheWay(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        Zombie zombie = target(helper, 4.5);
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        swing(helper, player, zombie, BodyPart.LEFT_LEG, AttackDirection.OVERHEAD, 6, result -> {
            String detail = ServerAttackController.lastDetail(player);
            RealisticDismemberment.LOGGER.info("Overhead at a leg: {}", detail);
            helper.assertTrue(!detail.contains("LEFT_LEG first") && !detail.contains("LEFT_THIGH first"),
                    "the first contact must be what the blade reaches first, not the aimed leg: " + detail);
            helper.succeed();
        });
    }

    /** One horizontal swing through both outstretched forearms: both parts hurt, the creature damaged once. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void oneSwingSeveralParts(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        Zombie zombie = target(helper, 4.5);
        // without knock-back the creature stays where the blade passes (the first contact's knock-back can push it out)
        zombie.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        swing(helper, player, zombie, BodyPart.RIGHT_FOREARM, AttackDirection.LEFT_TO_RIGHT, 6, result -> {
            Set<BodyPart> hit = parts(player, zombie);
            int events = DAMAGE_EVENTS.getOrDefault(zombie, new AtomicInteger()).get();
            RealisticDismemberment.LOGGER.info("Horizontal through the arms: parts {} damage events {} | {}", hit, events, ServerAttackController.lastDetail(player));
            helper.assertTrue(hit.contains(BodyPart.RIGHT_FOREARM) && hit.size() >= 2, "the blade went on through further parts: " + hit);
            helper.assertTrue(!ServerAttackController.lastDetail(player).contains("TORSO also") || !hit.contains(BodyPart.LEFT_FOREARM)
                    || ServerAttackController.lastDetail(player).indexOf("LEFT_FOREARM") < ServerAttackController.lastDetail(player).indexOf("TORSO"),
                    "nothing is reached behind the trunk once the blade is stuck in it: " + ServerAttackController.lastDetail(player));
            helper.assertTrue(events == 1, "the creature is damaged once per swing, events: " + events);
            var state = BodyStates.get(zombie);
            long damaged = hit.stream().filter(p -> state.healthRatio(p) < 1.0F || state.isSevered(p)).count();
            helper.assertTrue(damaged >= 2, "every crossed part took part damage: " + hit);
            helper.succeed();
        });
    }

    /** A swing compressed into a single tick still finds the limb (swept collision, no tunnelling). */
    @GameTest(template = ARENA, timeoutTicks = 60, batch = "rd_fast_swing")
    public static void fastSwingDoesNotTunnel(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        int previous = net.realisticdismemberment.config.DismembermentConfig.ACTIVE_ATTACK_TIME.get();
        net.realisticdismemberment.config.DismembermentConfig.ACTIVE_ATTACK_TIME.set(50);
        Zombie zombie = target(helper, 4.5);
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        swing(helper, player, zombie, BodyPart.RIGHT_FOREARM, AttackDirection.LEFT_TO_RIGHT, 6, result -> {
            net.realisticdismemberment.config.DismembermentConfig.ACTIVE_ATTACK_TIME.set(previous);
            Set<BodyPart> hit = parts(player, zombie);
            helper.assertTrue(hit.contains(BodyPart.RIGHT_FOREARM), "one-tick swing still hits the forearm: " + hit);
            helper.succeed();
        });
    }

    /** A swing that passes beside a second zombie does not damage it (no vanilla sweep). */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void noSweepDamage(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        listen();
        Zombie zombie = target(helper, 4.5);
        Zombie bystander = target(helper, 7.9);
        Player player = attacker(helper, 4.5, new ItemStack(Items.NETHERITE_SWORD));
        swing(helper, player, zombie, BodyPart.TORSO, AttackDirection.STAB, 6, result -> {
            helper.assertTrue(DAMAGE_EVENTS.getOrDefault(bystander, new AtomicInteger()).get() == 0, "bystander untouched");
            helper.assertTrue(DAMAGE_EVENTS.getOrDefault(zombie, new AtomicInteger()).get() == 1, "target hit once");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ wounds follow the blow

    private static void expectWound(GameTestHelper helper, AttackDirection direction, BodyPart aim, Set<Integer> kinds) {
        Zombie zombie = target(helper, 4.5);
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        swing(helper, player, zombie, aim, direction, 6, result -> {
            BodyPart first = null;
            for (BodyPart p : BodyPart.values()) {
                if (ServerAttackController.lastDetail(player).contains(" " + p.name() + " first")) {
                    first = p;
                }
            }
            helper.assertTrue(first != null, "no first contact: " + ServerAttackController.lastDetail(player));
            int[] wound = BodyStates.get(zombie).wound(first);
            RealisticDismemberment.LOGGER.info("Wound of {} on {}: kind {} face {} height {}", direction, first, wound[0], wound[1], wound[2]);
            helper.assertTrue(kinds.contains(wound[0]), direction + " left wound kind " + wound[0] + " on " + first + ", expected one of " + kinds);
            helper.assertTrue(wound[1] == 0, "on the front face (towards the attacker), face " + wound[1]);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void horizontalCutIsHorizontal(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectWound(helper, AttackDirection.LEFT_TO_RIGHT, BodyPart.RIGHT_LEG, Set.of(1, 2, 8)); // 0° ± 22.5°
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void overheadCutIsVertical(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectWound(helper, AttackDirection.OVERHEAD, BodyPart.HEAD, Set.of(4, 5, 6)); // 90° ± 22.5°
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void diagonalCutIsDiagonal(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectWound(helper, AttackDirection.DIAGONAL_DOWN_LEFT, BodyPart.TORSO, Set.of(2, 3, 4, 6, 7, 8)); // not horizontal, not vertical
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void thrustLeavesPuncture(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectWound(helper, AttackDirection.STAB, BodyPart.TORSO, Set.of(net.realisticdismemberment.bodypart.BodyState.WOUND_PUNCTURE));
    }

    // ------------------------------------------------------------------ reactions

    private static void expectReaction(GameTestHelper helper, BodyPart aim, AttackDirection direction, java.util.function.BiConsumer<Zombie, Vec3> check) {
        Zombie zombie = target(helper, 4.5);
        zombie.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0); // vanilla knock-back off: only the mod's reactions move it
        zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40.0);
        zombie.setHealth(40.0F);
        Vec3 start = zombie.position();
        Player player = attacker(helper, 4.5, new ItemStack(Items.NETHERITE_SWORD));
        swing(helper, player, zombie, aim, direction, 14, result -> check.accept(zombie, start));
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void legHitStumbles(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectReaction(helper, BodyPart.RIGHT_LEG, AttackDirection.LEFT_TO_RIGHT, (zombie, start) -> {
            helper.assertTrue(net.realisticdismemberment.combat.CombatStates.has(zombie, net.realisticdismemberment.combat.CombatState.STAGGER)
                    || net.realisticdismemberment.combat.CombatStates.has(zombie, net.realisticdismemberment.combat.CombatState.KNOCKDOWN)
                    || net.realisticdismemberment.combat.CombatStates.has(zombie, net.realisticdismemberment.combat.CombatState.CRAWLING),
                    "a blow to the leg makes it stumble: " + net.realisticdismemberment.combat.CombatStates.states(zombie));
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void headHitDazes(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        expectReaction(helper, BodyPart.HEAD, AttackDirection.OVERHEAD, (zombie, start) -> {
            helper.assertTrue(net.realisticdismemberment.combat.CombatStates.has(zombie, net.realisticdismemberment.combat.CombatState.STAGGER) || !zombie.isAlive(),
                    "a blow to the head dazes it: " + net.realisticdismemberment.combat.CombatStates.states(zombie));
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void torsoThrustShoves(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        Zombie[] z = new Zombie[1];
        Vec3[] s0 = new Vec3[1];
        expectReaction(helper, BodyPart.TORSO, AttackDirection.STAB, (zombie, start) -> {
            z[0] = zombie;
            s0[0] = start;
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(z[0] != null, "swing done");
            double moved = z[0].getZ() - s0[0].z;
            helper.assertTrue(moved > 0.05, "a thrust to the trunk shoves it back along the blow, moved " + moved);
        });
    }

    // ------------------------------------------------------------------ damage and charge

    /** A fully charged swing deals more than a quick one; both go through the normal damage pipeline. */
    @GameTest(template = ARENA, timeoutTicks = 100)
    public static void chargeRaisesDamage(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        Zombie quick = target(helper, 2.5);
        Zombie heavy = target(helper, 6.5);
        Player a = attacker(helper, 2.5, new ItemStack(Items.IRON_SWORD));
        Player b = attacker(helper, 6.5, new ItemStack(Items.IRON_SWORD));
        float[] lost = new float[2];
        Driver driver = new Driver(helper);
        driver.swing(a, quick, BodyPart.TORSO, AttackDirection.STAB, 2, r -> lost[0] = 1000.0F - quick.getHealth());
        driver.swing(b, heavy, BodyPart.TORSO, AttackDirection.STAB, 16, r -> lost[1] = 1000.0F - heavy.getHealth());
        helper.succeedWhen(() -> {
            helper.assertTrue(lost[0] > 0 && lost[1] > 0, "both hit: " + lost[0] + " " + lost[1]);
            RealisticDismemberment.LOGGER.info("Quick thrust {} damage, charged thrust {} damage", lost[0], lost[1]);
            helper.assertTrue(lost[1] > lost[0] * 1.3F, "charged " + lost[1] + " vs quick " + lost[0]);
        });
    }

    /** Severing still comes from the one sever formula: sharper weapons cut aimed limbs more often, a mace hardly ever. */
    @GameTest(template = ARENA, timeoutTicks = 1600, batch = "rd_directional_rates")
    public static void severRatesFollowWeapons(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        listen();
        Object[][] weapons = {{Items.WOODEN_SWORD, 0}, {Items.NETHERITE_SWORD, 0}, {Items.NETHERITE_AXE, 0}, {Items.MACE, 0}};
        int trials = 12;
        int[] severed = new int[weapons.length];
        int[] done = new int[1];
        Driver driver = new Driver(helper);
        for (int w = 0; w < weapons.length; w++) {
            int index = w;
            double x = 1.5 + w * 2.0;
            Player player = attacker(helper, x, new ItemStack((net.minecraft.world.item.Item) weapons[w][0]));
            Runnable[] next = new Runnable[1];
            int[] trial = {0};
            next[0] = () -> {
                if (trial[0]++ >= trials) {
                    done[0]++;
                    return;
                }
                Zombie zombie = target(helper, x);
                // an ordinary zombie: part health follows the creature's health
                zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20.0);
                zombie.setHealth(20.0F);
                // the rates are about the blade, not about stamina (0.6.0): each trial starts rested
                net.realisticdismemberment.combat.guard.Guard.setStamina(player, 1000.0F);
                driver.swing(player, zombie, BodyPart.RIGHT_FOREARM, AttackDirection.OVERHEAD, 14, r -> {
                    if (BodyStates.get(zombie).isSevered(BodyPart.RIGHT_FOREARM) || BodyStates.get(zombie).isSevered(BodyPart.RIGHT_ARM)) {
                        severed[index]++;
                    }
                    zombie.discard();
                    driver.later(14, next[0]);
                });
            };
            driver.later(1 + w, next[0]);
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(done[0] == weapons.length, "trials running");
            RealisticDismemberment.LOGGER.info("Directional forearm cuts in {} aimed overhead blows: wooden sword {}, netherite sword {}, netherite axe {}, mace {}",
                    trials, severed[0], severed[1], severed[2], severed[3]);
            helper.assertTrue(severed[1] >= severed[0], "netherite sword cuts at least as often as wood");
            helper.assertTrue(severed[2] > severed[3] && severed[1] > severed[3], "edges cut more than the mace");
            helper.assertTrue(severed[2] < trials || severed[1] < trials || severed[0] < trials, "never certain for every weapon");
        });
    }

    // ------------------------------------------------------------------ validation

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void forgedPacketsRefused(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        listen();
        Zombie zombie = target(helper, 4.5);
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        int id = IDS.getAndAdd(10);
        // release without a start
        helper.assertTrue(!ServerAttackController.release(player, new AttackReleasePayload(id + 5, AttackDirection.OVERHEAD.ordinal(), 300, zombie.getId(), 0, 1, 0)),
                "release without start refused");
        helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(id)), "start");
        // a repeated (replayed) start packet with the same id
        helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(id)), "replayed start refused");
        // an unknown direction
        helper.assertTrue(!ServerAttackController.release(player, new AttackReleasePayload(id, 99, 300, -1, 0, 0, 0)), "bad direction refused");
        // a wind-up longer than the server measured is capped: charge cannot be forged
        int id2 = IDS.getAndAdd(10);
        helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(id2)), "second start");
        helper.assertTrue(ServerAttackController.release(player, new AttackReleasePayload(id2, AttackDirection.STAB.ordinal(), 60000, zombie.getId(), 0, 1.2F, 0)),
                "release accepted");
        // a new start while the swing is still running is refused (attack rate)
        helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(id2 + 1)), "too early for the next attack");
        // switching weapons cancels a wind-up
        Player other = attacker(helper, 2.0, new ItemStack(Items.IRON_SWORD));
        int id3 = IDS.getAndAdd(10);
        helper.assertTrue(ServerAttackController.start(other, new AttackStartPayload(id3)), "start other");
        other.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        helper.assertTrue(!ServerAttackController.release(other, new AttackReleasePayload(id3, AttackDirection.OVERHEAD.ordinal(), 300, -1, 0, 0, 0)),
                "weapon swapped during the wind-up: refused");
        // no weapon, no directional attack
        Player unarmed = attacker(helper, 6.0, ItemStack.EMPTY);
        helper.assertTrue(!ServerAttackController.start(unarmed, new AttackStartPayload(IDS.getAndAdd(10))), "fists stay vanilla");
        helper.onEachTick(() -> ServerAttackController.tickPlayer(player));
        helper.runAfterDelay(20, () -> {
            String detail = ServerAttackController.lastDetail(player);
            helper.assertTrue(detail.contains("charge="), "swing ran: " + detail);
            float charge = Float.parseFloat(detail.replaceAll(".*charge=([0-9.,]+).*", "$1").replace(',', '.'));
            helper.assertTrue(charge < 0.05F, "claimed 60 s wind-up but released at once: charge " + charge);
            helper.succeed();
        });
    }

    /** A target locked far away cannot be hit: the server only damages what its own blade reaches. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void outOfReachTargetNotHit(GameTestHelper helper) {
        if (epicFightOwns(helper)) {
            return;
        }
        listen();
        Zombie far = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 8.5));
        Player player = attacker(helper, 4.5, new ItemStack(Items.NETHERITE_SWORD));
        swing(helper, player, far, BodyPart.TORSO, AttackDirection.LEFT_TO_RIGHT, 6, result -> {
            helper.assertTrue(result.creatures() == 0, "nothing in reach: " + ServerAttackController.lastDetail(player));
            helper.assertTrue(DAMAGE_EVENTS.getOrDefault(far, new AtomicInteger()).get() == 0, "far zombie untouched");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ one combat system per attack

    /**
     * Exactly one combat system owns a player's attacks: while another adapter (Epic Fight's battle mode) owns the
     * player, directional attacks are refused, so one blow is never processed by two systems.
     */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void oneCombatSystemOwnsAttacks(GameTestHelper helper) {
        listen();
        Player player = attacker(helper, 4.5, new ItemStack(Items.IRON_SWORD));
        net.realisticdismemberment.combat.integration.CombatAdapters.register(new net.realisticdismemberment.combat.integration.CombatAdapter() {
            @Override
            public String name() {
                return "test_owner";
            }

            @Override
            public boolean owns(Player p) {
                return p.getTags().contains("rd_owned");
            }
        });
        player.addTag("rd_owned");
        helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(IDS.getAndAdd(10))), "owned by another system: refused");
        String expectedOwner = net.neoforged.fml.ModList.get().isLoaded("epicfight") ? "epicfight" : "test_owner";
        helper.assertTrue(lastRejection(player).contains(expectedOwner), "reason names the owner: " + lastRejection(player));
        player.removeTag("rd_owned");
        if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            // Epic Fight owns melee in both of its modes
            helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(IDS.getAndAdd(10))), "Epic Fight installed: refused");
            helper.assertTrue(lastRejection(player).contains("epicfight"), "owned by Epic Fight: " + lastRejection(player));
        } else {
            helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(IDS.getAndAdd(10))), "without Epic Fight: accepted");
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ weapon profiles

    @GameTest(template = ARENA, timeoutTicks = 10)
    public static void weaponProfilesDiffer(GameTestHelper helper) {
        WeaponCombatProfile sword = WeaponProfileRegistry.of(new ItemStack(Items.IRON_SWORD));
        WeaponCombatProfile axe = WeaponProfileRegistry.of(new ItemStack(Items.IRON_AXE));
        WeaponCombatProfile mace = WeaponProfileRegistry.of(new ItemStack(Items.MACE));
        WeaponCombatProfile trident = WeaponProfileRegistry.of(new ItemStack(Items.TRIDENT));
        helper.assertTrue(sword.type() == WeaponType.SWORD && axe.type() == WeaponType.AXE && mace.type() == WeaponType.MACE && trident.type() == WeaponType.TRIDENT,
                "families");
        helper.assertTrue(ServerAttackController.recoveryMs(axe) > ServerAttackController.recoveryMs(sword), "axe recovers slower");
        helper.assertTrue(axe.force() > sword.force() && mace.force() > axe.force(), "heavier weapons hit harder");
        helper.assertTrue(mace.slashType() == net.realisticdismemberment.hit.AttackType.BLUNT, "mace crushes");
        helper.assertTrue(trident.reach() > sword.reach() && trident.canStab(), "trident reaches further and thrusts");
        WeaponCombatProfile dagger = WeaponCombatProfile.defaults(WeaponType.DAGGER);
        WeaponCombatProfile halberd = WeaponCombatProfile.defaults(WeaponType.HALBERD);
        helper.assertTrue(dagger.windupScale() < sword.windupScale() && dagger.reach() < sword.reach(), "dagger quick and short");
        helper.assertTrue(halberd.reach() > trident.reach() - 0.5F && halberd.arc() > sword.arc(), "halberd long and wide");
        helper.assertTrue(WeaponProfileRegistry.of(new ItemStack(Items.STICK)) == null && WeaponProfileRegistry.of(ItemStack.EMPTY) == null,
                "non-weapons keep the vanilla attack");
        helper.succeed();
    }
}
