package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.BodyPartHitEvent;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.HitInfo;

/** Combat states, crawling with real AI, and Epic Fight attacks with different weapons. */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatStateGameTests {
    private static final String ARENA = "arena";
    /** Every located hit, by target; filled by one listener registered on first use. */
    private static final Map<LivingEntity, List<HitInfo>> HITS = new ConcurrentHashMap<>();
    private static boolean listening;

    private CombatStateGameTests() {}

    private static void listen() {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((BodyPartHitEvent event) ->
                    HITS.computeIfAbsent(event.getEntity(), e -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(event.getHit()));
        }
    }

    /** Staggered creatures cannot attack and barely move; the state ends by itself. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void staggerBlocksAttacksAndExpires(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5, 2.0, 2.5));
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(6.5, 2.0, 6.5));
        CombatStates.stagger(zombie, 10);
        helper.assertTrue(CombatStates.has(zombie, CombatState.STAGGER), "stagger should be active");
        helper.assertTrue(zombie.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(CombatStates.STAGGER_MODIFIER) != null, "stagger slows down");
        float before = villager.getHealth();
        villager.hurt(villager.damageSources().mobAttack(zombie), 3.0F);
        helper.assertTrue(villager.getHealth() == before, "a staggered zombie must not deal damage");
        helper.runAfterDelay(15, () -> {
            helper.assertTrue(!CombatStates.has(zombie, CombatState.STAGGER), "stagger should have ended");
            helper.assertTrue(zombie.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(CombatStates.STAGGER_MODIFIER) == null, "speed restored");
            helper.succeed();
        });
    }

    /** Knocked down: lies with a low hitbox, then stands up again. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void knockdownLiesAndGetsUp(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        // the low hitbox only applies to creatures with a body state
        net.realisticdismemberment.core.BodyStates.get(zombie);
        CombatStates.knockDown(zombie, 15);
        helper.assertTrue(zombie.getPose() == Pose.SWIMMING && zombie.getBbHeight() < 1.0F, "knocked down zombie lies, h=" + zombie.getBbHeight());
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(!CombatStates.has(zombie, CombatState.KNOCKDOWN), "knock-down ended");
            helper.assertTrue(zombie.getPose() == Pose.STANDING && zombie.getBbHeight() > 1.5F, "stood up, pose " + zombie.getPose());
            helper.succeed();
        });
    }

    /** Without legs: crawling state, cannot stand up after a knock-down, still crawls to its target and attacks it. */
    @GameTest(template = ARENA, timeoutTicks = 400)
    public static void leglessZombieCrawlsAndAttacks(GameTestHelper helper) {
        helper.getLevel().setDayTime(18000); // night: the zombie must not burn
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5, 2.0, 2.0));
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 6.5));
        DismembermentApi.sever(zombie, BodyPart.LEFT_THIGH, null);
        DismembermentApi.sever(zombie, BodyPart.RIGHT_THIGH, null);
        helper.assertTrue(CombatStates.has(zombie, CombatState.CRAWLING), "legless zombie must be crawling");
        helper.assertTrue(CombatStates.has(zombie, CombatState.DISABLED_LIMB), "legless zombie has disabled limbs");
        CombatStates.knockDown(zombie, 5);
        zombie.setTarget(villager);
        double startZ = zombie.getZ();
        float villagerHealth = villager.getHealth();
        helper.runAfterDelay(10, () -> helper.assertTrue(zombie.getPose() == Pose.SWIMMING, "a crawler cannot get up after a knock-down"));
        helper.succeedWhen(() -> {
            helper.assertTrue(zombie.getPose() == Pose.SWIMMING, "still crawling");
            helper.assertTrue(zombie.getZ() < startZ - 1.0, "should have crawled towards the target");
            helper.assertTrue(villager.getHealth() < villagerHealth, "should have attacked its target");
        });
    }

    /** Without legs and arms nothing can drag the body: it cannot move at all. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void noLimbsNoMovement(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        for (BodyPart part : new BodyPart[]{BodyPart.LEFT_THIGH, BodyPart.RIGHT_THIGH, BodyPart.LEFT_ARM, BodyPart.RIGHT_ARM}) {
            DismembermentApi.sever(zombie, part, null);
        }
        double speed = zombie.getAttributeValue(Attributes.MOVEMENT_SPEED);
        helper.assertTrue(speed < 1.0E-6, "no limbs: speed must be 0, was " + speed);
        helper.succeed();
    }

    /** Badly hurt vital parts put the creature in a critical state that weakens its attacks (compared to a healthy one). */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void criticalInjuryWeakens(GameTestHelper helper) {
        Zombie healthy = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5, 2.0, 2.5));
        Zombie critical = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5, 2.0, 6.5));
        Villager a = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(6.5, 2.0, 2.5));
        Villager b = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(6.5, 2.0, 6.5));
        // same relative geometry for both attacks, so the same zone is struck
        healthy.setPos(a.getX() - 1.0, a.getY(), a.getZ());
        critical.setPos(b.getX() - 1.0, b.getY(), b.getZ());
        net.realisticdismemberment.core.BodyStates.get(critical).setHealthRatio(BodyPart.TORSO, 0.2F);
        CombatStates.refresh(critical);
        helper.assertTrue(CombatStates.has(critical, CombatState.CRITICAL_INJURY), "torso at 20% is a critical injury");
        helper.assertTrue(!CombatStates.has(healthy, CombatState.CRITICAL_INJURY), "the healthy zombie is not critical");
        float beforeA = a.getHealth();
        float beforeB = b.getHealth();
        a.hurt(a.damageSources().mobAttack(healthy), 4.0F);
        b.hurt(b.damageSources().mobAttack(critical), 4.0F);
        float normal = beforeA - a.getHealth();
        float weak = beforeB - b.getHealth();
        helper.assertTrue(normal > 0.0F && Math.abs(weak / normal - 0.75F) < 0.02F, "critical attacks deal 75%: normal " + normal + " critical " + weak);
        helper.succeed();
    }

    // ------------------------------------------------------------------ Epic Fight

    private static boolean epicFight() {
        return net.neoforged.fml.ModList.get().isLoaded("epicfight");
    }

    /**
     * Real Epic Fight zombies attack a villager with different weapons. Every hit must be located by the Epic Fight
     * provider and get a physically plausible attack type for that weapon.
     */
    @GameTest(template = ARENA, timeoutTicks = 800, batch = "epicfight_weapons")
    public static void epicFightWeaponTypes(GameTestHelper helper) {
        if (!epicFight()) {
            helper.succeed();
            return;
        }
        listen();
        DismembermentConfig.SEVER_CHANCE.set(0.0); // keep the targets in one piece so every weapon gets its hits
        record Case(Item item, List<AttackType> allowed, Villager target) {}
        List<Case> cases = new ArrayList<>();
        Item[] weapons = {Items.IRON_SWORD, Items.IRON_AXE, Items.TRIDENT, Items.IRON_SHOVEL};
        List<List<AttackType>> allowed = List.of(
                List.of(AttackType.SLASH, AttackType.PIERCE),           // sword: cuts, thrusts
                List.of(AttackType.SLASH, AttackType.PIERCE),           // axe: chops (a straight jab counts as a thrust)
                List.of(AttackType.PIERCE, AttackType.SLASH, AttackType.BLUNT), // trident: stabs, or edge/shaft when swung
                List.of(AttackType.BLUNT));                             // shovel: always blunt
        for (int i = 0; i < weapons.length; i++) {
            double x = 1.0 + i * 2.2;
            Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(x, 2.0, 1.5));
            villager.setInvulnerable(false);
            villager.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
            villager.setHealth(1000.0F);
            Zombie zombie = helper.spawn(EntityType.ZOMBIE, new Vec3(x, 2.0, 3.5));
            zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(weapons[i]));
            zombie.setTarget(villager);
            HITS.remove(villager);
            cases.add(new Case(weapons[i], allowed.get(i), villager));
        }
        helper.succeedWhen(() -> {
            for (Case c : cases) {
                List<HitInfo> hits = HITS.getOrDefault(c.target(), List.of());
                helper.assertTrue(hits.size() >= 2, c.item() + ": waiting for hits (" + hits.size() + ")");
                for (HitInfo hit : hits) {
                    // "epicfight-nearest": Epic Fight's collider touched the box but no posed blade point entered a zone in
                    // that tick; the adapter used the nearest zone (labelled as such since 0.5.1)
                    helper.assertTrue(hit.source().startsWith("epicfight"), c.item() + " hit located by " + hit.source());
                    helper.assertTrue(c.allowed().contains(hit.type()), c.item() + " produced " + hit.type() + " (weapon seen: " + hit.weapon() + ")");
                }
            }
            for (Case c : cases) {
                for (HitInfo hit : HITS.get(c.target())) {
                    RealisticDismemberment.LOGGER.info("Epic Fight {}: part={} type={} force={} dir={}", c.item(), hit.part(), hit.type(),
                            String.format("%.2f", hit.force()), hit.direction());
                }
            }
            DismembermentConfig.SEVER_CHANCE.set(0.85);
        });
    }

    /** Epic Fight knocking a creature down by itself is mirrored as our knock-down state (lying hit zones). */
    @GameTest(template = ARENA, timeoutTicks = 40, batch = "epicfight_stun")
    public static void epicFightStunMirrored(GameTestHelper helper) {
        if (!epicFight()) {
            helper.succeed();
            return;
        }
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        helper.assertTrue(EpicFightTestSupport.hasPatch(zombie), "the zombie should have an Epic Fight patch");
        EpicFightTestSupport.knockDown(zombie);
        helper.assertTrue(CombatStates.has(zombie, CombatState.KNOCKDOWN), "Epic Fight knock-down must be mirrored");
        // and the other way round: our stagger plays Epic Fight's own stun animation
        Zombie other = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5, 2.0, 2.5));
        CombatStates.stagger(other, 20);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(EpicFightTestSupport.isPlayingStun(other), "Epic Fight should be playing a stun animation");
            helper.succeed();
        });
    }
}
