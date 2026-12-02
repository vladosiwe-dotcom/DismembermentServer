package net.realisticdismemberment.gametest;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.guard.MobGuard;
import net.realisticdismemberment.combat.guard.Stance;
import net.realisticdismemberment.combat.server.MobArmory;
import net.realisticdismemberment.combat.server.MobAttackController;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * 0.7.0: armed mobs fight with directional blows (wound up, swept, dodgeable, blockable, parryable), spawn armed, and
 * stances change the fight. With Epic Fight all of it stays off (Epic Fight animates mob attacks itself).
 */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MobCombatGameTests {
    private static final String ARENA = "arena";
    private static final Map<LivingEntity, List<Integer>> OUTCOMES = new ConcurrentHashMap<>();
    private static boolean listening;

    private MobCombatGameTests() {}

    private static boolean epicFight(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            if (!listening) {
                listening = true;
                Guard.addListener((defender, kind, attacker, before, after) -> OUTCOMES.computeIfAbsent(defender, k -> new CopyOnWriteArrayList<>()).add(kind));
            }
            MobGuard.forcedBlock = false;
            MobGuard.forcedParry = false;
            return false;
        }
        Zombie zombie = swordZombie(helper, 4.5);
        helper.assertTrue(!MobAttackController.eligible(zombie), "Epic Fight animates mob attacks: no directional mob blows");
        Guard.setStance(zombie, Stance.OFFENSIVE);
        helper.assertTrue(Guard.stance(zombie) == Stance.NEUTRAL, "no stances next to Epic Fight");
        helper.succeed();
        return true;
    }

    private static Zombie swordZombie(GameTestHelper helper, double x) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(x, 2.0, 6.0));
        zombie.setYRot(180.0F);
        zombie.setYBodyRot(180.0F);
        zombie.setYHeadRot(180.0F);
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(500.0);
        zombie.setHealth(500.0F);
        Guard.clear(zombie);
        return zombie;
    }

    /**
     * The one being attacked: a sword-carrying zombie 1.4 blocks in front of the attacker (a zombie's vanilla striking
     * distance), facing it. (GameTest mock players are not in the world, so a blade cannot find them; a real player is
     * checked by the client and multiplayer checks.)
     */
    private static Zombie victim(GameTestHelper helper, double x) {
        Zombie victim = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(x, 2.0, 4.6));
        victim.setYRot(0.0F);
        victim.setYBodyRot(0.0F);
        victim.setYHeadRot(0.0F);
        victim.yHeadRotO = 0.0F;
        victim.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        victim.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        victim.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(200.0);
        victim.setHealth(200.0F);
        victim.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
        Guard.clear(victim);
        return victim;
    }

    private static boolean saw(LivingEntity defender, int kind) {
        return OUTCOMES.getOrDefault(defender, List.of()).contains(kind);
    }

    /** The vanilla instant hit becomes a visible swing; the blade lands only after the wind-up. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_mobcombat")
    public static void mobSwingsInsteadOfInstantHit(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = swordZombie(helper, 4.5);
        Zombie player = victim(helper, 4.5);
        helper.assertTrue(MobAttackController.eligible(zombie), "an armed zombie fights with directional blows");
        helper.assertTrue(!zombie.doHurtTarget(player), "no instant hit");
        helper.assertTrue(MobAttackController.swinging(zombie), "a swing started");
        long release = MobAttackController.releaseTick(zombie);
        long start = helper.getLevel().getGameTime();
        helper.assertTrue(release - start >= 7, "the wind-up is long enough to react to: " + (release - start) + " ticks");
        helper.runAfterDelay(5, () -> helper.assertTrue(player.getHealth() >= 200.0F, "nothing lands during the wind-up"));
        helper.succeedWhen(() -> {
            helper.assertTrue(player.getHealth() < 200.0F, "the blade hit after the release");
            RealisticDismemberment.LOGGER.info("Mob blow: wind-up {} ticks, damage {}", release - start, 200.0F - player.getHealth());
        });
    }

    /** A player who steps out of reach during the wind-up is not hit. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_mobcombat")
    public static void mobSwingCanBeDodged(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = swordZombie(helper, 4.5);
        Zombie player = victim(helper, 4.5);
        zombie.doHurtTarget(player);
        helper.runAfterDelay(3, () -> player.moveTo(player.getX(), player.getY(), player.getZ() - 3.0));
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(!MobAttackController.swinging(zombie), "the swing is over");
            helper.assertTrue(player.getHealth() >= 200.0F, "dodged: " + player.getHealth());
            helper.succeed();
        });
    }

    /** A player holding the guard blocks the mob's blow. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_mobcombat")
    public static void playerBlocksMobBlow(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie open = swordZombie(helper, 2.5);
        Zombie other = swordZombie(helper, 6.5);
        Zombie unguarded = victim(helper, 2.5);
        Zombie guarded = victim(helper, 6.5);
        helper.assertTrue(Guard.setBlocking(guarded, true), "guard up");
        open.doHurtTarget(unguarded);
        other.doHurtTarget(guarded);
        helper.succeedWhen(() -> {
            helper.assertTrue(unguarded.getHealth() < 200.0F, "the open player was hit");
            helper.assertTrue(saw(guarded, GuardEffectPayload.BLOCK), "blocked");
            float a = 200.0F - unguarded.getHealth();
            float b = 200.0F - guarded.getHealth();
            RealisticDismemberment.LOGGER.info("Mob blow: open {} damage, blocked {} damage", a, b);
            helper.assertTrue(b < a * 0.4F, "the block took most of it: " + b + " of " + a);
        });
    }

    /** A guard raised as the blow is released parries it: no damage, the mob staggers and its swing stops. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_mobcombat")
    public static void playerParriesMobBlow(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = swordZombie(helper, 4.5);
        Zombie player = victim(helper, 4.5);
        zombie.doHurtTarget(player);
        long release = MobAttackController.releaseTick(zombie);
        int stoppedBefore = MobAttackController.STATS[2];
        helper.onEachTick(() -> {
            if (helper.getLevel().getGameTime() == release - 1 && !Guard.isBlocking(player)) {
                Guard.setBlocking(player, true);
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(saw(player, GuardEffectPayload.PARRY), "parried");
            helper.assertTrue(player.getHealth() >= 200.0F, "no damage");
            helper.assertTrue(CombatStates.has(zombie, CombatState.STAGGER), "the zombie staggers");
            helper.assertTrue(!MobAttackController.swinging(zombie) && MobAttackController.STATS[2] > stoppedBefore, "its swing was stopped");
        });
    }

    /** Unarmed mobs and mobs that are not humanoid fighters keep vanilla instant hits. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "rd_mobcombat")
    public static void unarmedMobsHitAsInVanilla(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie zombie = swordZombie(helper, 4.5);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        Zombie player = victim(helper, 4.5);
        helper.assertTrue(!MobAttackController.eligible(zombie), "no weapon, no directional blows");
        helper.assertTrue(zombie.doHurtTarget(player) && player.getHealth() < 200.0F, "vanilla instant hit");
        var enderman = helper.spawnWithNoFreeWill(EntityType.ENDERMAN, new Vec3(2.5, 2.0, 6.0));
        enderman.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        helper.assertTrue(!MobAttackController.eligible(enderman), "endermen are not in the directional fighters tag");
        helper.succeed();
    }

    /** Zombies spawn with melee weapons, skeletons sometimes with a sword or axe instead of the bow. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "rd_mobcombat_armory")
    public static void mobsSpawnArmed(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        double zombieChance = DismembermentConfig.ZOMBIE_WEAPON_CHANCE.get();
        double skeletonChance = DismembermentConfig.SKELETON_MELEE_CHANCE.get();
        try {
            DismembermentConfig.ZOMBIE_WEAPON_CHANCE.set(1.0);
            DismembermentConfig.SKELETON_MELEE_CHANCE.set(1.0);
            Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5, 2.0, 6.0));
            zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            helper.assertTrue(MobArmory.arm(zombie, zombie.getRandom()), "zombie armed");
            helper.assertTrue(WeaponProfileRegistry.of(zombie.getMainHandItem()) != null, "with a melee weapon: " + zombie.getMainHandItem());
            Skeleton skeleton = helper.spawnWithNoFreeWill(EntityType.SKELETON, new Vec3(4.5, 2.0, 6.0));
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            helper.assertTrue(MobArmory.arm(skeleton, skeleton.getRandom()), "skeleton armed");
            helper.assertTrue(!skeleton.getMainHandItem().is(Items.BOW) && WeaponProfileRegistry.of(skeleton.getMainHandItem()) != null,
                    "sword or axe instead of the bow: " + skeleton.getMainHandItem());
            WitherSkeleton wither = helper.spawnWithNoFreeWill(EntityType.WITHER_SKELETON, new Vec3(6.5, 2.0, 6.0));
            wither.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
            helper.assertTrue(!MobArmory.arm(wither, wither.getRandom()) && wither.getMainHandItem().is(Items.STONE_SWORD), "wither skeletons keep their sword");
            DismembermentConfig.ZOMBIE_WEAPON_CHANCE.set(0.0);
            DismembermentConfig.SKELETON_MELEE_CHANCE.set(0.0);
            Zombie plain = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(3.5, 2.0, 7.0));
            plain.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            helper.assertTrue(!MobArmory.arm(plain, plain.getRandom()) && plain.getMainHandItem().isEmpty(), "chance 0: stays unarmed");
        } finally {
            DismembermentConfig.ZOMBIE_WEAPON_CHANCE.set(zombieChance);
            DismembermentConfig.SKELETON_MELEE_CHANCE.set(skeletonChance);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ stances

    /** The offensive stance hits harder, the defensive one softer. */
    @GameTest(template = ARENA, timeoutTicks = 100, batch = "rd_stances")
    public static void stancesChangeDamage(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Stance[] stances = {Stance.NEUTRAL, Stance.OFFENSIVE, Stance.DEFENSIVE};
        float[] lost = new float[3];
        int[] done = {0};
        var driver = new DirectionalCombatGameTests.Driver(helper);
        for (int i = 0; i < 3; i++) {
            int index = i;
            Zombie target = DirectionalCombatGameTests.target(helper, 1.5 + 3.0 * i);
            Player p = DirectionalCombatGameTests.attacker(helper, 1.5 + 3.0 * i, new ItemStack(Items.IRON_SWORD));
            Guard.clear(p);
            Guard.setStance(p, stances[i]);
            helper.assertTrue(Guard.stance(p) == stances[i], "stance set");
            driver.swing(p, target, net.realisticdismemberment.bodypart.BodyPart.TORSO, net.realisticdismemberment.combat.direction.AttackDirection.STAB, 10, r -> {
                lost[index] = 1000.0F - target.getHealth();
                done[0]++;
            });
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(done[0] == 3, "swings running");
            RealisticDismemberment.LOGGER.info("Stance damage: neutral {}, offensive {}, defensive {}", lost[0], lost[1], lost[2]);
            helper.assertTrue(lost[1] > lost[0] * 1.08F && lost[2] < lost[0] * 0.93F, "offensive > neutral > defensive: " + lost[0] + " " + lost[1] + " " + lost[2]);
        });
    }

    /** A sword in the defensive stance parries a blow that would only be blocked in the neutral stance. */
    @GameTest(template = ARENA, timeoutTicks = 40, batch = "rd_stances")
    public static void defensiveStanceParriesLater(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        Zombie neutral = swordZombie(helper, 2.5);
        Zombie defensive = swordZombie(helper, 6.5);
        Guard.setStance(defensive, Stance.DEFENSIVE);
        Guard.setBlocking(neutral, true);
        Guard.setBlocking(defensive, true);
        Player a = DirectionalCombatGameTests.attacker(helper, 2.5, new ItemStack(Items.IRON_SWORD));
        Player b = DirectionalCombatGameTests.attacker(helper, 6.5, new ItemStack(Items.IRON_SWORD));
        // 7 ticks after the guard went up: past the neutral window (5), inside the defensive sword's (x1.6 = 8)
        helper.runAfterDelay(7, () -> {
            a.attack(neutral);
            b.attack(defensive);
            helper.assertTrue(saw(neutral, GuardEffectPayload.BLOCK) && !saw(neutral, GuardEffectPayload.PARRY), "neutral: blocked");
            helper.assertTrue(saw(defensive, GuardEffectPayload.PARRY), "defensive: parried");
            helper.succeed();
        });
    }

    /** Stances follow the weapon: an axe in the offensive stance breaks a guard faster than a sword. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "rd_stances")
    public static void stanceModifiersFollowTheWeapon(GameTestHelper helper) {
        if (epicFight(helper)) {
            return;
        }
        var sword = WeaponProfileRegistry.of(new ItemStack(Items.IRON_SWORD));
        var axe = WeaponProfileRegistry.of(new ItemStack(Items.IRON_AXE));
        helper.assertTrue(Stance.OFFENSIVE.mods(axe).guardDamage() > Stance.OFFENSIVE.mods(sword).guardDamage(), "axes break guards");
        helper.assertTrue(Stance.DEFENSIVE.mods(sword).parryWindow() > Stance.DEFENSIVE.mods(axe).parryWindow(), "swords parry best");
        helper.assertTrue(Stance.OFFENSIVE.mods(sword).incomingDamage() > 1.0F && Stance.DEFENSIVE.mods(sword).speed() < 1.0F, "every stance has a price");
        helper.assertTrue(Stance.OFFENSIVE.mods(null).damage() == 1.0F, "no weapon, no stance");
        Zombie zombie = swordZombie(helper, 4.5);
        double speed = zombie.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        Guard.setStance(zombie, Stance.DEFENSIVE);
        helper.assertTrue(zombie.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) < speed, "defensive stance is slower");
        Guard.setStance(zombie, Stance.NEUTRAL);
        helper.assertTrue(Math.abs(zombie.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) - speed) < 1.0E-6, "and back");
        helper.succeed();
    }
}
