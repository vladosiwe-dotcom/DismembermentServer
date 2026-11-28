package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.anatomy.AnatomyProfiles;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.core.Decapitation;
import net.realisticdismemberment.core.SeverFormula;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;

/** Stage 5 (neck and decapitation sequence) and stage 6 (arrows: lodging, passing through, limits). */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HeadAndArrowGameTests {
    private static final String ARENA = "arena";
    private static final java.util.Map<LivingEntity, List<Entity>> HIT_BY = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean listening;

    private HeadAndArrowGameTests() {}

    private static void listen() {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> {
                if (e.getSource().getDirectEntity() instanceof Projectile p) {
                    HIT_BY.computeIfAbsent(e.getEntity(), k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(p);
                }
            });
        }
    }

    private static Zombie zombie(GameTestHelper helper, double x, double z) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(x, 2.0, z));
        zombie.setYRot(0.0F);
        zombie.setYBodyRot(0.0F);
        zombie.yBodyRotO = 0.0F;
        zombie.setYHeadRot(0.0F);
        // very tough, so fast test arrows hurt the parts without killing the creatures
        zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(500.0);
        zombie.setHealth(500.0F);
        return zombie;
    }

    private static Arrow arrow(GameTestHelper helper, Vec3 from, Vec3 velocity) {
        Arrow arrow = new Arrow(helper.getLevel(), from.x, from.y, from.z, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        arrow.setDeltaMovement(velocity);
        arrow.setNoGravity(true);
        helper.getLevel().addFreshEntity(arrow);
        return arrow;
    }

    private static Vec3 zone(Zombie zombie, BodyPart part) {
        return BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(part);
    }

    // ------------------------------------------------------------------ stage 5

    /** The head stays on for the separation ticks, then exactly one physical head appears, then the creature dies. */
    @GameTest(template = ARENA, timeoutTicks = 80)
    public static void decapitationIsASequence(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        int separation = Decapitation.separationTicks();
        helper.assertTrue(separation > 0, "separation ticks must be configured");
        helper.assertTrue(DismembermentApi.sever(zombie, BodyPart.NECK, null), "cut the neck");
        long start = helper.getTick();
        helper.assertTrue(BodyStates.get(zombie).isSevered(BodyPart.NECK), "the server state is cut at once");
        helper.onEachTick(() -> {
            long elapsed = helper.getTick() - start;
            int heads = helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, helper.getBounds().inflate(4),
                    p -> p.sourceEntityId() == zombie.getId()).size();
            if (elapsed < separation) {
                helper.assertTrue(heads == 0, "head spawned too early, at tick " + elapsed);
                helper.assertTrue(!zombie.isDeadOrDying(), "died before the head left, at tick " + elapsed);
            } else if (elapsed > separation + 2 && elapsed < separation + 6) {
                helper.assertTrue(heads == 1, "exactly one head after the separation, found " + heads);
            } else if (elapsed > separation + 30) {
                helper.assertTrue(zombie.isRemoved(), "the creature dies after its head left");
                helper.succeed();
            }
        });
    }

    private static HitInfo neckCut(Zombie zombie) {
        return new HitInfo(BodyPart.NECK, zombie.position(), new Vec3(1, 0, 0), AttackType.SLASH, 1.5F, new ItemStack(Items.IRON_SWORD),
                null, "test", HitShape.POINT);
    }

    /** Low overall health and accumulated damage raise the neck's sever chance; neither makes it certain. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void neckChanceModifiers(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        var stats = AnatomyProfiles.get(AnatomyProfiles.UNDEAD).statsOrDefault(BodyPart.NECK);
        HitInfo hit = neckCut(zombie);
        double full = SeverFormula.chance(zombie, BodyPart.NECK, hit, AttackType.SLASH, 0.3F, stats, PartCondition.WOUNDED, 0.0F, null, false);
        zombie.setHealth(zombie.getMaxHealth() * 0.2F);
        double low = SeverFormula.chance(zombie, BodyPart.NECK, hit, AttackType.SLASH, 0.3F, stats, PartCondition.WOUNDED, 0.0F, null, false);
        double lowAccumulated = SeverFormula.chance(zombie, BodyPart.NECK, hit, AttackType.SLASH, 0.3F, stats, PartCondition.WOUNDED, 1.5F, null, false);
        double arm = SeverFormula.chance(zombie, BodyPart.RIGHT_ARM, hit, AttackType.SLASH, 0.3F, stats, PartCondition.WOUNDED, 0.0F, null, false);
        zombie.setHealth(zombie.getMaxHealth());
        double armFull = SeverFormula.chance(zombie, BodyPart.RIGHT_ARM, hit, AttackType.SLASH, 0.3F, stats, PartCondition.WOUNDED, 0.0F, null, false);
        RealisticDismemberment.LOGGER.info("Neck chance: full health {} low health {} +accumulated {}; arm low {} arm full {}", full, low, lowAccumulated, arm, armFull);
        helper.assertTrue(low > full, "low health raises the neck chance");
        helper.assertTrue(lowAccumulated > low || lowAccumulated >= 0.9, "accumulated damage raises it further");
        helper.assertTrue(lowAccumulated <= 0.9, "never certain");
        helper.assertTrue(arm == armFull, "low health only affects the neck");
        double sword = SeverFormula.chance(zombie, BodyPart.NECK, hit, AttackType.SLASH, 0.15F, stats, PartCondition.WOUNDED, 0.0F, null, false);
        double mace = SeverFormula.chance(zombie, BodyPart.NECK, hit, AttackType.BLUNT, 0.0F, stats, PartCondition.WOUNDED, 0.0F, null, false);
        helper.assertTrue(full > sword && sword > mace, "sharper cuts more: " + full + " > " + sword + " > " + mace);
        helper.succeed();
    }

    // ------------------------------------------------------------------ stage 6

    /** A slow arrow stops in the arm it hits and stays stuck in that very part. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void arrowLodgesInStruckPart(GameTestHelper helper) {
        listen();
        Zombie zombie = zombie(helper, 4.5, 4.5);
        Vec3 arm = zone(zombie, BodyPart.RIGHT_ARM);
        Arrow arrow = arrow(helper, arm.add(-2.5, 0, 0), new Vec3(1.2, 0, 0));
        helper.succeedWhen(() -> {
            BodyState state = BodyStates.get(zombie);
            helper.assertTrue(HIT_BY.getOrDefault(zombie, List.of()).contains(arrow), "the arrow hit");
            helper.assertTrue(state.stuck(BodyPart.RIGHT_ARM) == 1, "stuck in the right arm, stuck=" + state.stuck(BodyPart.RIGHT_ARM));
            helper.assertTrue(state.totalStuck() == 1 && zombie.getArrowCount() == 1, "one stuck arrow in total, vanilla count " + zombie.getArrowCount());
            helper.assertTrue(arrow.isRemoved(), "a lodged arrow is consumed as in vanilla");
        });
    }

    /** A fast arrow goes through an intact forearm (damaging it, not cutting it) and hits the next zombie. */
    @GameTest(template = ARENA, timeoutTicks = 60, batch = "rd_no_sever")
    public static void fastArrowPassesThroughIntactLimb(GameTestHelper helper) {
        listen();
        net.realisticdismemberment.config.DismembermentConfig.SEVER_CHANCE.set(0.0);
        Zombie first = zombie(helper, 3.5, 4.5);
        Vec3 forearm = zone(first, BodyPart.RIGHT_FOREARM);
        Zombie second = zombie(helper, 6.5, forearm.z - helper.absoluteVec(Vec3.ZERO).z);
        Arrow arrow = arrow(helper, forearm.add(-2.5, 0, 0), new Vec3(3.2, 0, 0));
        helper.succeedWhen(() -> {
            BodyState state = BodyStates.get(first);
            helper.assertTrue(HIT_BY.getOrDefault(second, List.of()).contains(arrow), "the same arrow reaches the second zombie");
            helper.assertTrue(state.healthRatio(BodyPart.RIGHT_FOREARM) < 1.0F && !state.isSevered(BodyPart.RIGHT_FOREARM),
                    "the forearm is damaged but attached");
            helper.assertTrue(state.stuck(BodyPart.RIGHT_FOREARM) == 0, "an arrow that went through is not stuck there");
            helper.assertTrue(HIT_BY.get(first).stream().filter(e -> e == arrow).count() == 1, "the first zombie was hit once");
            net.realisticdismemberment.config.DismembermentConfig.SEVER_CHANCE.set(0.85);
        });
    }

    /** The skull stops even a fast arrow: it lodges in the head, nothing behind is hit. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void skullStopsArrows(GameTestHelper helper) {
        listen();
        Zombie first = zombie(helper, 4.5, 3.5);
        Vec3 head = zone(first, BodyPart.HEAD);
        Zombie second = zombie(helper, 4.5, 6.5);
        Arrow arrow = arrow(helper, head.add(0, 0, -2.5), new Vec3(0, 0, 3.5));
        helper.succeedWhen(() -> {
            BodyState state = BodyStates.get(first);
            helper.assertTrue(state.healthRatio(BodyPart.HEAD) < 1.0F, "head hit");
            helper.assertTrue(state.stuck(BodyPart.HEAD) == 1, "the arrow lodges in the head");
            helper.assertTrue(!HIT_BY.getOrDefault(second, List.of()).contains(arrow), "nothing behind the skull is hit");
        });
    }

    /** One projectile passes through at most maxPenetrations creatures. */
    @GameTest(template = ARENA, timeoutTicks = 80, batch = "rd_no_sever")
    public static void penetrationLimit(GameTestHelper helper) {
        listen();
        net.realisticdismemberment.config.DismembermentConfig.SEVER_CHANCE.set(0.0);
        int max = net.realisticdismemberment.config.DismembermentConfig.MAX_PENETRATIONS.get();
        List<Zombie> line = new ArrayList<>();
        for (int i = 0; i < max + 2; i++) {
            line.add(zombie(helper, 2.0 + i * 1.4, 4.5));
        }
        Vec3 forearm = zone(line.get(0), BodyPart.RIGHT_FOREARM);
        Arrow arrow = arrow(helper, forearm.add(-0.9, 0, 0), new Vec3(20.0, 0, 0));
        helper.runAfterDelay(30, () -> {
            int hit = 0;
            for (Zombie z : line) {
                if (HIT_BY.getOrDefault(z, List.of()).contains(arrow)) {
                    hit++;
                }
            }
            RealisticDismemberment.LOGGER.info("Arrow hit {} of {} zombies in a line (max penetrations {})", hit, line.size(), max);
            helper.assertTrue(hit == max + 1, "passes through " + max + " and stops in the next: hit " + hit + " of " + line.size());
            net.realisticdismemberment.config.DismembermentConfig.SEVER_CHANCE.set(0.85);
            helper.succeed();
        });
    }

    /** Crossbow bolts cut more often than bow arrows under the same conditions; neither is certain. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void crossbowBeatsBow(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        var stats = AnatomyProfiles.get(AnatomyProfiles.UNDEAD).statsOrDefault(BodyPart.RIGHT_ARM);
        Arrow bow = new Arrow(helper.getLevel(), 0, 0, 0, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        Arrow bolt = new Arrow(helper.getLevel(), 0, 0, 0, new ItemStack(Items.ARROW), new ItemStack(Items.CROSSBOW));
        HitInfo hit = new HitInfo(BodyPart.RIGHT_ARM, zombie.position(), new Vec3(1, 0, 0), AttackType.PIERCE, 3.0F, ItemStack.EMPTY, null, "test", HitShape.POINT);
        var level = helper.getLevel();
        double bowChance = SeverFormula.chance(zombie, BodyPart.RIGHT_ARM, hit, AttackType.PIERCE,
                net.realisticdismemberment.weapon.WeaponStatsRegistry.projectile(bow, level).cuttingEfficiency(), stats, PartCondition.BROKEN, 0.0F, bow, false);
        double boltChance = SeverFormula.chance(zombie, BodyPart.RIGHT_ARM, hit, AttackType.PIERCE,
                net.realisticdismemberment.weapon.WeaponStatsRegistry.projectile(bolt, level).cuttingEfficiency(), stats, PartCondition.BROKEN, 0.0F, bolt, false);
        RealisticDismemberment.LOGGER.info("Arrow sever chance: bow {} crossbow {}", bowChance, boltChance);
        helper.assertTrue(boltChance > bowChance && boltChance < 0.9, "crossbow " + boltChance + " vs bow " + bowChance);
        helper.succeed();
    }

    /** Arrows stuck in a limb leave with it when it is cut off. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void stuckArrowsLeaveWithLimb(GameTestHelper helper) {
        listen();
        Zombie zombie = zombie(helper, 4.5, 4.5);
        Vec3 arm = zone(zombie, BodyPart.RIGHT_FOREARM);
        arrow(helper, arm.add(-2.5, 0, 0), new Vec3(1.2, 0, 0));
        helper.runAfterDelay(15, () -> {
            BodyState state = BodyStates.get(zombie);
            helper.assertTrue(state.stuck(BodyPart.RIGHT_FOREARM) == 1, "stuck in the forearm first");
            DismembermentApi.sever(zombie, BodyPart.RIGHT_ARM, null);
            helper.assertTrue(state.totalStuck() == 0 && zombie.getArrowCount() == 0, "the stuck arrow left with the arm");
            helper.succeed();
        });
    }
}
