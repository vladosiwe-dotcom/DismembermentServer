package net.realisticdismemberment.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.core.BodyStates;

/** Stage 10 (crawling through the world) and stage 12 (saved data: reload and migration from older versions). */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CrawlAndSaveGameTests {
    private static final String ARENA = "arena";

    private CrawlAndSaveGameTests() {}

    private static Zombie legless(GameTestHelper helper, Vec3 at) {
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, at);
        DismembermentApi.sever(zombie, BodyPart.LEFT_THIGH, null);
        DismembermentApi.sever(zombie, BodyPart.RIGHT_THIGH, null);
        return zombie;
    }

    /**
     * A crawler is low: it gets through a one-block-high gap in a wall that a standing zombie could not pass, without
     * ever overlapping a block (no clipping into the wall or the floor).
     */
    @GameTest(template = ARENA, timeoutTicks = 400)
    public static void crawlerPassesLowGap(GameTestHelper helper) {
        helper.getLevel().setDayTime(18000);
        // a wall across the arena at z = 4 with a gap of one block height at x = 4 (floor is y = 1)
        for (int x = 0; x < 9; x++) {
            for (int y = 2; y <= 4; y++) {
                if (!(x == 4 && y == 2)) {
                    helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE);
                }
            }
        }
        Zombie zombie = legless(helper, new Vec3(4.5, 2.0, 1.5));
        BlockPos goal = new BlockPos(4, 2, 7);
        helper.onEachTick(() -> {
            if (zombie.getPose() == Pose.SWIMMING || zombie.tickCount > 5) {
                helper.assertTrue(helper.getLevel().noCollision(zombie, zombie.getBoundingBox().deflate(1.0E-3)),
                        "crawler overlaps a block at " + zombie.position());
            }
            Vec3 target = helper.absoluteVec(Vec3.atBottomCenterOf(goal));
            zombie.getNavigation().moveTo(target.x, target.y, target.z, 1.0);
            if (zombie.getZ() > helper.absoluteVec(new Vec3(0, 0, 6.0)).z) {
                helper.assertTrue(zombie.getPose() == Pose.SWIMMING, "crawled through, still lying");
                helper.succeed();
            }
        });
    }

    /** A crawler's posture and speed come back after the creature is saved and loaded (chunk reload, restart). */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void crawlingRestoredAfterReload(GameTestHelper helper) {
        Zombie zombie = legless(helper, new Vec3(4.5, 2.0, 4.5));
        double speed = zombie.getAttributeValue(Attributes.MOVEMENT_SPEED);
        CompoundTag tag = zombie.saveWithoutId(new CompoundTag());
        zombie.discard();
        Zombie copy = (Zombie) EntityType.ZOMBIE.create(helper.getLevel());
        copy.load(tag);
        copy.setUUID(java.util.UUID.randomUUID());
        helper.getLevel().addFreshEntity(copy);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(BodyStates.get(copy).isSevered(BodyPart.LEFT_THIGH) && BodyStates.get(copy).isSevered(BodyPart.RIGHT_THIGH),
                    "legs still gone");
            helper.assertTrue(CombatStates.has(copy, CombatState.CRAWLING), "crawling state restored");
            helper.assertTrue(copy.getPose() == Pose.SWIMMING, "lying pose restored, pose " + copy.getPose());
            double restored = copy.getAttributeValue(Attributes.MOVEMENT_SPEED);
            helper.assertTrue(Math.abs(restored - speed) < 1.0E-4, "speed " + restored + " vs before " + speed);
            helper.succeed();
        });
    }

    /** Data saved by 0.1/0.2 (health, condition, revision only) still loads; the new fields start empty. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void loadsOldSaveFormat(GameTestHelper helper) {
        CompoundTag old = new CompoundTag();
        ListTag health = new ListTag();
        ListTag condition = new ListTag();
        for (BodyPart part : BodyPart.values()) {
            boolean cut = part == BodyPart.RIGHT_FOREARM;
            health.add(FloatTag.valueOf(cut ? 0.0F : part == BodyPart.LEFT_LEG ? 0.5F : 1.0F));
            condition.add(IntTag.valueOf((cut ? PartCondition.SEVERED : part == BodyPart.LEFT_LEG ? PartCondition.WOUNDED : PartCondition.HEALTHY).ordinal()));
        }
        old.put("health", health);
        old.put("condition", condition);
        old.putInt("revision", 7);
        BodyState state = BodyState.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow();
        helper.assertTrue(state.isSevered(BodyPart.RIGHT_FOREARM), "cut part kept");
        helper.assertTrue(Math.abs(state.healthRatio(BodyPart.LEFT_LEG) - 0.5F) < 1.0E-4, "wounded part kept");
        helper.assertTrue(state.totalStuck() == 0, "no stuck arrows in old data");
        // and it round-trips in the current format
        var saved = BodyState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
        BodyState again = BodyState.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        helper.assertTrue(again.isSevered(BodyPart.RIGHT_FOREARM) && Math.abs(again.healthRatio(BodyPart.LEFT_LEG) - 0.5F) < 1.0E-4,
                "round trip");
        helper.succeed();
    }
}
