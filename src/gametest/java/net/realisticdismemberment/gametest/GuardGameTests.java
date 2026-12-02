package net.realisticdismemberment.gametest;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.guard.MobGuard;
import net.realisticdismemberment.combat.network.AttackStartPayload;
import net.realisticdismemberment.combat.server.ServerAttackController;

/**
 * 0.6.0: block, parry, guard break, stamina, heavy attacks, combos and ripostes of the mod's own combat (no Epic Fight),
 * and mobs that guard. With Epic Fight installed the whole guard system is off.
 */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuardGameTests {
    private static final String ARENA = "arena";
    private static final Map<LivingEntity, List<Integer>> OUTCOMES = new ConcurrentHashMap<>();
    private static boolean listening;
    private static int ids = 1_000_000;

    private GuardGameTests() {}

    private static void listen() {
        if (!listening) {
            listening = true;
            Guard.addListener((defender, kind, attacker, before, after) -> OUTCOMES.computeIfAbsent(defender, k -> new CopyOnWriteArrayList<>()).add(kind));
        }
    }

    /** With Epic Fight, guard and stamina are Epic Fight's business: the mod's own guard is off. */
    private static boolean epicFight(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            listen();
            MobGuard.forcedBlock = false; // only the mob-guard tests let mobs decide (in their own batches)
            MobGuard.forcedParry = false;
            return false;
        }
        Zombie zombie = guardian(helper, 4.5, true);
        helper.assertTrue(!Guard.active(), "guard is off next to Epic Fight");
        helper.assertTrue(!Guard.setBlocking(zombie, true) || !Guard.isBlocking(zombie) || !Guard.active(), "nothing can raise a guard");
        helper.assertTrue(Guard.spend(zombie, 1000.0F), "no stamina limits");
        helper.succeed();
        return true;
    }

    /** A tough sword-carrying zombie, facing the player (or away from it). */
    private static Zombie guardian(GameTestHelper helper, double x, boolean facing) {
        Zombie zombie = DirectionalCombatGameTests.target(helper, x);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        float yaw = facing ? 180.0F : 0.0F;
        zombie.setYRot(yaw);
        zombie.setYBodyRot(yaw);
        zombie.yBodyRotO = yaw;
        zombie.setYHeadRot(yaw);
        zombie.yHeadRotO = yaw;
        Guard.clear(zombie);
        return zombie;
    }

    private static Player sword(GameTestHelper helper, double x) {
        return DirectionalCombatGameTests.attacker(helper, x, new ItemStack(Items.IRON_SWORD));
    }

    private static boolean saw(LivingEntity defender, int kind) {
        return OUTCOMES.getOrDefault(defender, List.of()).contains(kind);
    }

    // ------------------------------------------------------------------ block

    /** A raised guard takes most of a blow from the front; the same blow from behind goes through. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_guard")
    public static void blockOnlyCoversTheFront(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie open = guardian(helper, 1.5, true);
        Zombie guarded = guardian(helper, 4.5, true);
        Zombie turned = guardian(helper, 7.5, false);
        Guard.setBlocking(guarded, true);
        Guard.setBlocking(turned, true);
        helper.assertTrue(Guard.isBlocking(guarded) && Guard.isBlocking(turned), "guards raised");
        float[] lost = new float[3];
        int[] done = {0};
        var driver = new DirectionalCombatGameTests.Driver(helper);
        Zombie[] targets = {open, guarded, turned};
        for (int i = 0; i < 3; i++) {
            int index = i;
            Player p = sword(helper, 1.5 + 3.0 * i);
            // held long past the parry window, so a raised guard blocks instead of parrying
            driver.swing(p, targets[i], BodyPart.TORSO, AttackDirection.STAB, 10, r -> {
                lost[index] = 1000.0F - targets[index].getHealth();
                done[0]++;
            });
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(done[0] == 3, "swings running");
            RealisticDismemberment.LOGGER.info("Guard: open {} damage, blocked {} damage, guard turned away {} damage", lost[0], lost[1], lost[2]);
            helper.assertTrue(lost[0] > 0.0F, "the open zombie was hit");
            helper.assertTrue(saw(guarded, GuardEffectPayload.BLOCK), "a block was registered");
            helper.assertTrue(lost[1] < lost[0] * 0.4F, "the guard took most of it: " + lost[1] + " of " + lost[0]);
            helper.assertTrue(Guard.stamina(guarded) < Guard.maxStamina(guarded), "blocking cost stamina");
            helper.assertTrue(!saw(turned, GuardEffectPayload.BLOCK) && lost[2] >= lost[0] * 0.9F, "a guard facing away covers nothing: " + lost[2]);
        });
    }

    /** Raised just as the blow comes: a parry. No damage, the attacker staggers and its swing stops; a riposte is open. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_guard")
    public static void parryStopsTheBlow(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = guardian(helper, 4.5, true);
        Player player = sword(helper, 4.5);
        var driver = new DirectionalCombatGameTests.Driver(helper);
        int hold = 8;
        driver.swing(player, zombie, BodyPart.TORSO, AttackDirection.STAB, hold, r -> {
            RealisticDismemberment.LOGGER.info("Parry: {}", ServerAttackController.lastDetail(player));
            helper.assertTrue(saw(zombie, GuardEffectPayload.PARRY), "parried");
            helper.assertTrue(zombie.getHealth() >= 1000.0F, "a parried blow does no damage: " + zombie.getHealth());
            helper.assertTrue(CombatStates.has(player, CombatState.STAGGER), "the attacker is thrown off balance");
            helper.assertTrue(ServerAttackController.lastDetail(player).contains("parried"), "the swing stopped at the guard: " + ServerAttackController.lastDetail(player));
            helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(ids++)), "a staggered attacker cannot attack");
            helper.assertTrue(Guard.consumeRiposte(zombie), "the defender may riposte");
            helper.succeed();
        });
        driver.later(hold, () -> Guard.setBlocking(zombie, true)); // the same tick the attack is released
    }

    /** A guard with too little stamina breaks: part of the blow comes through and the defender staggers. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_guard")
    public static void guardBreaksWithoutStamina(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = guardian(helper, 4.5, true);
        Guard.setBlocking(zombie, true);
        Guard.setStamina(zombie, 0.5F);
        Player player = sword(helper, 4.5);
        new DirectionalCombatGameTests.Driver(helper).swing(player, zombie, BodyPart.TORSO, AttackDirection.STAB, 10, r -> {
            helper.assertTrue(saw(zombie, GuardEffectPayload.BREAK), "guard broken");
            helper.assertTrue(zombie.getHealth() < 1000.0F, "the blow came through");
            helper.assertTrue(!Guard.isBlocking(zombie) && Guard.guardBroken(zombie), "guard down for a while");
            helper.assertTrue(CombatStates.has(zombie, CombatState.STAGGER), "the defender staggers");
            helper.assertTrue(!Guard.setBlocking(zombie, true), "a broken guard cannot be raised again at once");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ stamina, heavy attacks, combos

    /** A light attack costs its stamina at the start, a fully charged one is heavy and costs more. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_guard")
    public static void heavyAttacksCostMoreStamina(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie a = guardian(helper, 2.5, true);
        Zombie b = guardian(helper, 6.5, true);
        Player light = sword(helper, 2.5);
        Player heavy = sword(helper, 6.5);
        var driver = new DirectionalCombatGameTests.Driver(helper);
        float[] after = new float[2];
        int[] done = {0};
        driver.swing(light, a, BodyPart.TORSO, AttackDirection.STAB, 2, r -> done[0]++);
        driver.swing(heavy, b, BodyPart.TORSO, AttackDirection.STAB, 18, r -> {
            helper.assertTrue(ServerAttackController.lastDetail(heavy).contains("HEAVY"), "charged swing is heavy: " + ServerAttackController.lastDetail(heavy));
            done[0]++;
        });
        driver.later(3, () -> after[0] = Guard.stamina(light));
        driver.later(19, () -> after[1] = Guard.stamina(heavy));
        helper.succeedWhen(() -> {
            helper.assertTrue(done[0] == 2, "swings running");
            float max = Guard.maxStamina(light);
            RealisticDismemberment.LOGGER.info("Stamina after a light attack {}, after a heavy one {} (of {})", after[0], after[1], max);
            helper.assertTrue(Math.abs(max - after[0] - 2.0F) < 0.2F, "light attack costs 2: " + after[0]);
            helper.assertTrue(Math.abs(max - after[1] - 5.0F) < 0.2F, "heavy attack costs 5: " + after[1]);
            helper.assertTrue(!ServerAttackController.lastDetail(light).contains("HEAVY"), "a quick swing is light");
        });
    }

    /** Without stamina the attack is refused. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "rd_guard")
    public static void noStaminaNoAttack(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Player player = sword(helper, 4.5);
        Guard.setStamina(player, 0.5F);
        helper.assertTrue(!ServerAttackController.start(player, new AttackStartPayload(ids++)), "refused");
        helper.assertTrue(ServerAttackController.lastRefusal(player).contains("stamina"), "for stamina: " + ServerAttackController.lastRefusal(player));
        Guard.setStamina(player, 20.0F);
        helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(ids++)), "accepted with stamina back");
        helper.succeed();
    }

    /** An attack started in the recovery of the last one chains on as a combo (faster wind-up), up to the combo limit. */
    @GameTest(template = ARENA, timeoutTicks = 160, batch = "rd_guard")
    public static void combosChain(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = guardian(helper, 4.5, true);
        zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0); // stays in reach
        Player player = sword(helper, 4.5);
        var driver = new DirectionalCombatGameTests.Driver(helper);
        List<String> details = new CopyOnWriteArrayList<>();
        driver.swing(player, zombie, BodyPart.TORSO, AttackDirection.LEFT_TO_RIGHT, 3, r1 -> {
            details.add(ServerAttackController.lastDetail(player));
            driver.swing(player, zombie, BodyPart.TORSO, AttackDirection.RIGHT_TO_LEFT, 3, r2 -> {
                details.add(ServerAttackController.lastDetail(player));
                driver.swing(player, zombie, BodyPart.TORSO, AttackDirection.LEFT_TO_RIGHT, 3, r3 -> {
                    details.add(ServerAttackController.lastDetail(player));
                    // combo limit 3: a fourth attack during this recovery must wait
                    boolean fourth = ServerAttackController.start(player, new AttackStartPayload(ids++));
                    RealisticDismemberment.LOGGER.info("Combo: {} | fourth: {} {} | distance {} health {}", details, fourth, ServerAttackController.lastRefusal(player),
                            zombie.distanceTo(player), zombie.getHealth());
                    helper.assertTrue(details.get(1).contains("combo 2") && details.get(2).contains("combo 3"), "chained: " + details);
                    helper.assertTrue(details.stream().allMatch(d -> d.contains(" first ")), "every attack of the combo hit: " + details);
                    helper.assertTrue(!fourth && ServerAttackController.lastRefusal(player).contains("combo limit"), "limit: " + ServerAttackController.lastRefusal(player));
                    helper.succeed();
                });
            });
        });
    }

    /** A player parries a zombie's blow: no damage, the zombie staggers, and the player's next attack is a fast riposte. */
    @GameTest(template = ARENA, timeoutTicks = 40, batch = "rd_guard")
    public static void playerParriesMobAndRipostes(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = guardian(helper, 4.5, true);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); // an unarmed zombie: a vanilla instant hit (armed ones swing, see MobCombatGameTests)
        Player player = sword(helper, 4.5);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, zombie.getEyePosition());
        helper.assertTrue(Guard.setBlocking(player, true), "guard raised: " + Guard.guardRefusal(player));
        float health = player.getHealth();
        zombie.doHurtTarget(player);
        helper.assertTrue(saw(player, GuardEffectPayload.PARRY), "parried");
        helper.assertTrue(player.getHealth() >= health, "no damage");
        helper.assertTrue(CombatStates.has(zombie, CombatState.STAGGER), "zombie staggered");
        int riposteId = ids++;
        helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(riposteId)), "riposte accepted");
        helper.assertTrue(!Guard.isBlocking(player), "attacking lowers the guard");
        var driver = new DirectionalCombatGameTests.Driver(helper);
        driver.later(2, () -> {
            helper.assertTrue(ServerAttackController.release(player, new net.realisticdismemberment.combat.network.AttackReleasePayload(riposteId,
                    AttackDirection.STAB.ordinal(), 100, -1, 0, 0, 0)), "released: " + ServerAttackController.lastRefusal(player));
        });
        helper.onEachTick(() -> ServerAttackController.tickPlayer(player));
        helper.succeedWhen(() -> helper.assertTrue(ServerAttackController.lastDetail(player).contains("riposte"),
                "riposte: " + ServerAttackController.lastDetail(player)));
    }

    /** Raising the guard during a wind-up drops the attack (a feint): its release is refused. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "rd_guard")
    public static void guardFeintsTheWindup(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Player player = sword(helper, 4.5);
        int id = ids++;
        helper.assertTrue(ServerAttackController.start(player, new AttackStartPayload(id)), "wind-up");
        helper.assertTrue(Guard.setBlocking(player, true), "guard raised");
        helper.assertTrue(!ServerAttackController.release(player, new net.realisticdismemberment.combat.network.AttackReleasePayload(id,
                AttackDirection.OVERHEAD.ordinal(), 300, -1, 0, 0, 0)), "the feinted attack cannot be released");
        helper.assertTrue(Guard.isBlocking(player), "guard stays up");
        helper.succeed();
    }

    // ------------------------------------------------------------------ mobs

    private static void mobGuards(GameTestHelper helper, boolean parry) {
        if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            epicFight(helper);
            return;
        }
        listen();
        MobGuard.forcedBlock = true;
        MobGuard.forcedParry = parry;
        Zombie zombie = guardian(helper, 4.5, true);
        Player player = sword(helper, 4.5);
        new DirectionalCombatGameTests.Driver(helper).swing(player, zombie, BodyPart.TORSO, AttackDirection.STAB, 14, r -> {
            int kind = parry ? GuardEffectPayload.PARRY : GuardEffectPayload.BLOCK;
            RealisticDismemberment.LOGGER.info("Mob guard ({}): {} | health {}", parry ? "parry" : "block", OUTCOMES.get(zombie), zombie.getHealth());
            helper.assertTrue(saw(zombie, kind), "the zombie " + (parry ? "parried" : "blocked") + ": " + OUTCOMES.get(zombie));
            helper.assertTrue(MobGuard.planned(zombie) || Guard.isBlocking(zombie) || parry, "guard held through the blow");
            MobGuard.forcedBlock = false;
            MobGuard.forcedParry = false;
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_guard_mob_block")
    public static void mobBlocks(GameTestHelper helper) {
        mobGuards(helper, false);
    }

    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_guard_mob_parry")
    public static void mobParries(GameTestHelper helper) {
        mobGuards(helper, true);
    }
}
