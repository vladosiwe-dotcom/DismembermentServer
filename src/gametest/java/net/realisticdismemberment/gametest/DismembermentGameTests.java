package net.realisticdismemberment.gametest;

import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.detached.DetachedPartTracker;
import net.realisticdismemberment.hit.HitResolver;

/**
 * Server-side checks of the real damage pipeline: hits go through {@code LivingEntity.hurt}, NeoForge events and
 * the mod's hit providers exactly as in play.
 */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DismembermentGameTests {
    private static final String ARENA = "arena";

    private DismembermentGameTests() {}

    /** Deterministic severing for the tests that need it. */
    private static void deterministic() {
        DismembermentConfig.SEVER_CHANCE.set(1.0);
        DismembermentConfig.SEVER_THRESHOLD.set(0.0);
    }

    private static Zombie zombieFacingSouth(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 4.5));
        zombie.setYRot(0.0F);
        zombie.setYBodyRot(0.0F);
        zombie.yBodyRotO = 0.0F;
        zombie.setYHeadRot(0.0F);
        return zombie;
    }

    /**
     * Severing is never guaranteed (at most 90% per blow), so tests that need a cut repeat the same aimed blow on
     * fresh zombies. Every attempt must strike the expected part; at least one must cut it off.
     */
    private static Zombie untilSevered(GameTestHelper helper, BodyPart expected, java.util.function.Function<Zombie, Void> strike) {
        StringBuilder log = new StringBuilder();
        for (int attempt = 1; attempt <= 12; attempt++) {
            Zombie zombie = zombieFacingSouth(helper);
            strike.apply(zombie);
            BodyState state = BodyStates.get(zombie);
            helper.assertTrue(state.healthRatio(expected) < 1.0F || state.isSevered(expected),
                    "attempt " + attempt + " must strike " + expected.id() + ": " + describe(state));
            if (state.isSevered(expected)) {
                return zombie;
            }
            log.append(attempt).append(':').append(state.condition(expected)).append(' ');
            zombie.discard();
        }
        throw new net.minecraft.gametest.framework.GameTestAssertException(expected.id() + " never severed in 12 aimed blows: " + log);
    }

    private static String describe(BodyState state) {
        StringBuilder sb = new StringBuilder();
        for (BodyPart part : BodyPart.values()) {
            sb.append(part.id()).append('=').append(state.condition(part)).append(String.format("(%.2f) ", state.healthRatio(part)));
        }
        return sb.toString();
    }

    /** A sword swing aimed at the zombie's right shoulder cuts the arm off, the sword falls, a detached arm appears. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void swordSeversAimedArm(GameTestHelper helper) {
        deterministic();
        Zombie zombie = untilSevered(helper, BodyPart.RIGHT_ARM, z0 -> {
            z0.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            z0.setDropChance(EquipmentSlot.MAINHAND, 2.0F);
            Vec3 z = z0.position();
            Player player = helper.makeMockPlayer(GameType.SURVIVAL);
            // the zombie faces +Z, so its right side is -X
            player.moveTo(z.x - 1.6, z.y, z.z, 0.0F, 0.0F);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(z.x - 0.37, z.y + 1.3, z.z));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_SWORD));
            z0.hurt(player.damageSources().playerAttack(player), 12.0F);
            player.discard();
            return null;
        });
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(!state.isMissing(BodyPart.LEFT_ARM) && !state.isMissing(BodyPart.HEAD), "other parts must stay: " + describe(state));
        helper.assertTrue(zombie.getMainHandItem().isEmpty(), "the severed hand still holds the sword");
        helper.assertTrue(zombie.isLeftHanded(), "the zombie should switch to its remaining (left) arm");
        helper.succeedWhen(() -> {
            AABB area = helper.getBounds().inflate(2);
            List<DetachedPartEntity> parts = helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area);
            helper.assertTrue(parts.stream().anyMatch(p -> p.rootPart() == BodyPart.RIGHT_ARM && p.sourceEntityId() == zombie.getId()
                    && p.segments().contains(BodyPart.RIGHT_FOREARM)), "a detached right arm with its forearm must exist");
            helper.assertTrue(!helper.getLevel().getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(Items.IRON_SWORD)).isEmpty(),
                    "the sword should have dropped");
        });
    }

    /** The same swing aimed low at the forearm takes only the forearm. */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void lowSwingSeversForearmOnly(GameTestHelper helper) {
        deterministic();
        Zombie zombie = untilSevered(helper, BodyPart.RIGHT_FOREARM, z0 -> {
            Player player = helper.makeMockPlayer(GameType.SURVIVAL);
            // zombies hold their arms straight forward: the forearm is in front of the body at shoulder height
            Vec3 forearm = net.realisticdismemberment.hit.BodyFrame.of(z0, net.realisticdismemberment.bodypart.BodyLayout.BIPED_ARMS_FORWARD, false)
                    .zoneCenter(BodyPart.RIGHT_FOREARM);
            player.moveTo(forearm.x - 1.6, forearm.y - player.getEyeHeight(), forearm.z, 0.0F, 0.0F);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, forearm);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            z0.hurt(player.damageSources().playerAttack(player), 12.0F);
            player.discard();
            return null;
        });
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(state.isSevered(BodyPart.RIGHT_FOREARM) && !state.isSevered(BodyPart.RIGHT_ARM),
                "only the right forearm should be severed: " + describe(state));
        helper.succeed();
    }

    /** An arrow flying at head height damages the head and nothing else. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void arrowHitsHead(GameTestHelper helper) {
        Zombie zombie = zombieFacingSouth(helper);
        Vec3 z = zombie.position();
        Arrow arrow = new Arrow(EntityType.ARROW, helper.getLevel());
        arrow.setPos(z.x, z.y + 1.72, z.z + 3.0);
        arrow.shoot(0.0, 0.0, -1.0, 2.0F, 0.0F);
        arrow.setNoGravity(true);
        helper.getLevel().addFreshEntity(arrow);
        helper.succeedWhen(() -> {
            BodyState state = BodyStates.peek(zombie);
            helper.assertTrue(state != null && state.healthRatio(BodyPart.HEAD) < 1.0F, "the head should be hit");
            for (BodyPart part : BodyPart.values()) {
                if (part != BodyPart.HEAD) {
                    helper.assertTrue(state.healthRatio(part) >= 1.0F, part.id() + " should be untouched: " + describe(state));
                }
            }
        });
    }

    /** Fall damage lands on the legs. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void fallDamageHurtsLegs(GameTestHelper helper) {
        Zombie zombie = zombieFacingSouth(helper);
        zombie.hurt(zombie.damageSources().fall(), 6.0F);
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(state.healthRatio(BodyPart.LEFT_LEG) < 1.0F && state.healthRatio(BodyPart.RIGHT_LEG) < 1.0F, "legs: " + describe(state));
        helper.assertTrue(state.healthRatio(BodyPart.HEAD) >= 1.0F && state.healthRatio(BodyPart.TORSO) >= 1.0F, "upper body: " + describe(state));
        helper.succeed();
    }

    /** One leg: limping speed. Both legs: the zombie falls, crawls with a low hitbox and cannot jump. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void legLossLimpsThenCrawls(GameTestHelper helper) {
        Zombie zombie = zombieFacingSouth(helper);
        helper.assertTrue(DismembermentApi.sever(zombie, BodyPart.RIGHT_THIGH, null), "sever right thigh");
        AttributeModifier limp = zombie.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(BehaviorController.SPEED_MODIFIER);
        helper.assertTrue(limp != null && Math.abs(limp.amount() - (Math.sqrt(DismembermentConfig.ONE_LEG_SPEED.get()) - 1.0)) < 1.0E-4,
                "one-leg speed modifier expected, got " + limp);
        helper.assertTrue(DismembermentApi.sever(zombie, BodyPart.LEFT_LEG, null), "sever left shin");
        AttributeModifier crawl = zombie.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(BehaviorController.SPEED_MODIFIER);
        helper.assertTrue(crawl != null && Math.abs(crawl.amount() - (Math.sqrt(DismembermentConfig.CRAWL_SPEED.get()) - 1.0)) < 1.0E-4,
                "crawl speed modifier expected, got " + crawl);
        helper.assertTrue(zombie.getPose() == Pose.SWIMMING, "the zombie should be prone, pose " + zombie.getPose());
        helper.assertTrue(zombie.getBbHeight() < 1.0F, "crawling hitbox should be low, height " + zombie.getBbHeight());
        AttributeModifier jump = zombie.getAttribute(Attributes.JUMP_STRENGTH).getModifier(BehaviorController.JUMP_MODIFIER);
        helper.assertTrue(jump != null && jump.amount() <= -0.999, "a legless zombie cannot jump");
        helper.succeed();
    }

    /** Cutting the neck decapitates and kills; the head becomes a detached part. */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void decapitationKills(GameTestHelper helper) {
        Zombie zombie = zombieFacingSouth(helper);
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        helper.assertTrue(DismembermentApi.sever(zombie, BodyPart.NECK, null), "sever neck");
        helper.assertTrue(BodyStates.get(zombie).isMissing(BodyPart.HEAD), "the head goes with the neck");
        helper.assertTrue(zombie.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "the helmet falls with the head");
        helper.succeedWhen(() -> {
            helper.assertTrue(zombie.isRemoved(), "a decapitated zombie must die and be removed after its death animation, health="
                    + zombie.getHealth() + " deathTime=" + zombie.deathTime);
            AABB area = helper.getBounds().inflate(2);
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area, p -> p.rootPart() == BodyPart.NECK
                    && p.segments().contains(BodyPart.HEAD) && p.sourceEntityId() == zombie.getId()).size() == 1, "exactly one detached head, found "
                    + helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area, p -> p.sourceEntityId() == zombie.getId()).stream()
                    .map(p -> p.rootPart() + "" + p.segments()).toList());
        });
    }

    /** A massive slash to the neck through the normal damage pipeline also decapitates. */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void slashToNeckDecapitates(GameTestHelper helper) {
        deterministic();
        boolean killing = DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.get();
        DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.set(false); // the neck must come off by damage, not as a finishing blow
        Zombie zombie;
        try {
            zombie = untilSevered(helper, BodyPart.NECK, z0 -> {
                Vec3 z = z0.position();
                Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                // straight from the front at neck height (22.5..25.5 model px of 32)
                double neckY = z.y + 24.0 / 32.0 * z0.getBbHeight();
                player.moveTo(z.x, neckY - player.getEyeHeight(), z.z + 1.5, 180.0F, 0.0F);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(z.x, neckY, z.z));
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_AXE));
                // the neck must first be critically damaged: blows accumulate
                for (int i = 0; i < 3 && !BodyStates.get(z0).isSevered(BodyPart.NECK) && z0.isAlive(); i++) {
                    z0.invulnerableTime = 0;
                    z0.hurt(player.damageSources().playerAttack(player), 6.0F);
                }
                player.discard();
                return null;
            });
        } finally {
            DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.set(killing);
        }
        helper.succeedWhen(() -> helper.assertTrue(zombie.isRemoved() && zombie.getHealth() == 0.0F,
                "decapitated zombie must die normally, health=" + zombie.getHealth()));
    }

    /** A skeleton that loses a hand drops its bow: bows need both hands. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void skeletonLosesBowWithHand(GameTestHelper helper) {
        Skeleton skeleton = helper.spawnWithNoFreeWill(EntityType.SKELETON, new Vec3(4.5, 2.0, 4.5));
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        helper.assertTrue(DismembermentApi.sever(skeleton, BodyPart.LEFT_FOREARM, null), "sever left forearm");
        helper.assertTrue(skeleton.getMainHandItem().isEmpty(), "bow should be gone, holding " + skeleton.getMainHandItem());
        helper.succeed();
    }

    /** Armless skeletons cannot attack; armless zombies still bite, weaker. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void armlessAttackers(GameTestHelper helper) {
        Skeleton skeleton = helper.spawnWithNoFreeWill(EntityType.SKELETON, new Vec3(2.5, 2.0, 2.5));
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(6.5, 2.0, 6.5));
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5, 2.0, 4.5));
        for (BodyPart arm : new BodyPart[]{BodyPart.LEFT_ARM, BodyPart.RIGHT_ARM}) {
            DismembermentApi.sever(skeleton, arm, null);
            DismembermentApi.sever(zombie, arm, null);
        }
        float before = villager.getHealth();
        boolean hurt = villager.hurt(villager.damageSources().mobAttack(skeleton), 4.0F);
        helper.assertTrue(!hurt && villager.getHealth() == before, "an armless skeleton must not deal damage");
        villager.invulnerableTime = 0;
        villager.hurt(villager.damageSources().mobAttack(zombie), 4.0F);
        float bitten = before - villager.getHealth();
        helper.assertTrue(bitten > 0.0F && bitten < 4.0F, "an armless zombie bites for reduced damage, dealt " + bitten);
        helper.succeed();
    }

    /** Heavy damage that does not cut breaks the part: it stays attached but is useless. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void bluntBlowBreaksArm(GameTestHelper helper) {
        deterministic();
        Zombie zombie = zombieFacingSouth(helper);
        Vec3 z = zombie.position();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.moveTo(z.x - 1.6, z.y, z.z, 0.0F, 0.0F);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(z.x - 0.37, z.y + 1.3, z.z));
        // a stick is tagged as a blunt weapon; with a zero sever chance the destroyed arm must break, not come off
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        DismembermentConfig.SEVER_CHANCE.set(0.0);
        zombie.hurt(player.damageSources().playerAttack(player), 16.0F);
        player.discard();
        BodyState state = BodyStates.get(zombie);
        DismembermentConfig.SEVER_CHANCE.set(1.0);
        helper.assertTrue(state.condition(BodyPart.RIGHT_ARM) == PartCondition.BROKEN, "right arm should be broken: " + describe(state));
        helper.assertTrue(!state.isSevered(BodyPart.RIGHT_ARM), "a blunt blow must not cut");
        helper.succeed();
    }

    /** The configured maximum of detached parts is enforced, oldest first. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "limits")
    public static void detachedPartLimit(GameTestHelper helper) {
        int previous = DismembermentConfig.MAX_DETACHED_PARTS.get();
        DismembermentConfig.MAX_DETACHED_PARTS.set(3);
        try {
            for (int i = 0; i < 3; i++) {
                Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(2.5 + i * 2, 2.0, 4.5));
                DismembermentApi.sever(zombie, BodyPart.LEFT_ARM, null);
                DismembermentApi.sever(zombie, BodyPart.RIGHT_ARM, null);
            }
            int alive = DetachedPartTracker.count(helper.getLevel());
            helper.assertTrue(alive <= 3, "at most 3 detached parts may exist, found " + alive);
        } finally {
            DismembermentConfig.MAX_DETACHED_PARTS.set(previous);
        }
        helper.succeed();
    }

    /** Detached parts fall, come to rest on the floor and are removed when their lifetime ends. */
    @GameTest(template = ARENA, timeoutTicks = 80)
    public static void detachedPartFallsAndRests(GameTestHelper helper) {
        Zombie zombie = zombieFacingSouth(helper);
        DismembermentApi.sever(zombie, BodyPart.LEFT_ARM, null);
        AABB area = helper.getBounds().inflate(2);
        helper.succeedWhen(() -> {
            List<DetachedPartEntity> parts = helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area);
            helper.assertTrue(parts.size() == 1, "one part expected, found " + parts.size());
            DetachedPartEntity part = parts.get(0);
            helper.assertTrue(part.onGround() && part.isResting(), "the part should come to rest on the floor, pos=" + part.position()
                    + " v=" + part.getDeltaMovement());
            // the arena floor is the stone layer at relative y=1, so its top surface is relative y=2
            double floor = helper.absoluteVec(new Vec3(0, 2, 0)).y;
            helper.assertTrue(Math.abs(part.getY() - floor) < 0.05, "resting on top of the floor, y=" + part.getY() + " floor=" + floor);
        });
    }

    /** Body state survives saving and loading the creature. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void bodyStatePersists(GameTestHelper helper) {
        Zombie zombie = zombieFacingSouth(helper);
        DismembermentApi.sever(zombie, BodyPart.RIGHT_FOREARM, null);
        net.minecraft.nbt.CompoundTag tag = zombie.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        Zombie copy = EntityType.ZOMBIE.create(helper.getLevel());
        copy.load(tag);
        BodyState state = BodyStates.get(copy);
        helper.assertTrue(state.isSevered(BodyPart.RIGHT_FOREARM) && !state.isSevered(BodyPart.RIGHT_ARM), "loaded state: " + describe(state));
        helper.succeed();
    }

    /** With Epic Fight installed, its hit provider is registered ahead of the vanilla one. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void epicFightProviderRegistered(GameTestHelper helper) {
        boolean loaded = net.neoforged.fml.ModList.get().isLoaded("epicfight");
        boolean registered = HitResolver.providers().stream().anyMatch(p -> p.name().equals("epicfight"));
        helper.assertTrue(loaded == registered, "epicfight loaded=" + loaded + " but provider registered=" + registered);
        if (loaded) {
            helper.assertTrue(HitResolver.providers().get(0).name().equals("epicfight"), "Epic Fight provider must be queried first");
        }
        helper.succeed();
    }

    /** Hits seen by {@link #epicFightZombieAttackIsLocated}; the listener is registered once. */
    private static final java.util.List<net.realisticdismemberment.api.BodyPartHitEvent> EPIC_FIGHT_HITS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean listening;

    /**
     * A real Epic Fight zombie attacks a villager: the damage comes from an attack animation, and the hit must be
     * located by the Epic Fight provider (weapon collider position and swing), not by the vanilla fallback.
     */
    @GameTest(template = ARENA, timeoutTicks = 600, batch = "epicfight")
    public static void epicFightZombieAttackIsLocated(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            helper.succeed();
            return;
        }
        if (!listening) {
            listening = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.realisticdismemberment.api.BodyPartHitEvent event) -> EPIC_FIGHT_HITS.add(event));
        }
        EPIC_FIGHT_HITS.clear();
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5, 2.0, 3.0));
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 6.0));
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        zombie.setTarget(villager);
        helper.succeedWhen(() -> {
            var hit = EPIC_FIGHT_HITS.stream().filter(e -> e.getEntity() == villager).findFirst();
            helper.assertTrue(hit.isPresent(), "no hit on the villager yet");
            helper.assertTrue(hit.get().getHit().source().equals("epicfight"),
                    "the hit was located by '" + hit.get().getHit().source() + "' instead of the Epic Fight provider");
            RealisticDismemberment.LOGGER.info("Epic Fight hit located: part={} type={} force={} point={} dir={}",
                    hit.get().getHit().part(), hit.get().getHit().type(), hit.get().getHit().force(),
                    hit.get().getHit().point(), hit.get().getHit().direction());
        });
    }
}
