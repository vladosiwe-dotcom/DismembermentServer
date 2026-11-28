package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartZone;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.hit.BodyFrame;

/**
 * Every body part of every creature named in the task, one at a time: located by a real attack through the damage
 * pipeline, and cut off with the correct detached piece.
 */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MobCoverageGameTests {
    private static final String ARENA = "arena";

    private static final List<Mob> DECAPITATED = new ArrayList<>();

    private MobCoverageGameTests() {}

    private static final List<EntityType<? extends Mob>> MOBS = List.of(EntityType.ZOMBIE, EntityType.SKELETON, EntityType.HUSK,
            EntityType.DROWNED, EntityType.VILLAGER, EntityType.PILLAGER, EntityType.VINDICATOR, EntityType.WITCH);

    private static Mob spawn(GameTestHelper helper, EntityType<? extends Mob> type) {
        Mob mob = helper.spawnWithNoFreeWill(type, new Vec3(4.5, 2.0, 4.5));
        mob.setYRot(0.0F);
        mob.setYBodyRot(0.0F);
        mob.yBodyRotO = 0.0F;
        mob.setYHeadRot(0.0F);
        return mob;
    }

    /** Finds an approach (from the side, front, back or above) whose ray reaches this zone first. */
    private record Aim(Vec3 eye, Vec3 target) {}

    private static Aim aimFor(Mob mob, CreatureAdapter adapter, BodyPart part) {
        BodyFrame frame = BodyFrame.of(mob, adapter.layout(mob), false);
        PartZone zone = adapter.layout(mob).zone(part);
        float yaw = mob.yBodyRot * net.minecraft.util.Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-net.minecraft.util.Mth.sin(yaw), 0, net.minecraft.util.Mth.cos(yaw));
        Vec3 right = new Vec3(-net.minecraft.util.Mth.cos(yaw), 0, -net.minecraft.util.Mth.sin(yaw));
        List<Vec3> approaches = new ArrayList<>();
        if (part.side() == BodyPart.Side.RIGHT) {
            approaches.add(right);
        } else if (part.side() == BodyPart.Side.LEFT) {
            approaches.add(right.scale(-1));
        }
        approaches.add(forward);
        approaches.add(forward.scale(-1));
        approaches.add(new Vec3(0, 1, 0));
        float[][] offsets = {{0.5F, 0.5F, 0.5F}, {0.5F, 0.8F, 0.5F}, {0.5F, 0.2F, 0.5F}, {0.3F, 0.5F, 0.5F}, {0.7F, 0.5F, 0.5F}};
        for (Vec3 approach : approaches) {
            for (float[] o : offsets) {
                Vec3 target = frame.toWorld(zone.minX() + (zone.maxX() - zone.minX()) * o[0],
                        zone.minY() + (zone.maxY() - zone.minY()) * o[1], zone.minZ() + (zone.maxZ() - zone.minZ()) * o[2]);
                Vec3 eye = target.add(approach.scale(1.8));
                if (frame.raycast(eye, target.subtract(eye), Set.of()) == part) {
                    return new Aim(eye, target);
                }
            }
        }
        throw new IllegalStateException(part.id() + " of " + mob.getType().toShortString() + " cannot be reached by any approach");
    }

    /** Each part, one creature at a time, hit by a real sword swing aimed at it: exactly that part takes the damage. */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void everyPartIsLocatedOnEveryMob(GameTestHelper helper) {
        List<String> failures = new ArrayList<>();
        int checked = 0;
        for (EntityType<? extends Mob> type : MOBS) {
            Mob probe = spawn(helper, type);
            CreatureAdapter adapter = AdapterRegistry.find(probe);
            probe.discard();
            helper.assertTrue(adapter != null && adapter.supportsDismemberment(), type.toShortString() + " must have a dismemberment adapter");
            for (PartZone zone : adapter.layout(probe).zones()) {
                Mob mob = spawn(helper, type);
                Aim aim = aimFor(mob, adapter, zone.part());
                Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                player.moveTo(aim.eye().x, aim.eye().y - player.getEyeHeight(), aim.eye().z, 0.0F, 0.0F);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, aim.target());
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_SWORD));
                mob.hurt(player.damageSources().playerAttack(player), 2.0F);
                BodyState state = BodyStates.get(mob);
                for (BodyPart other : BodyPart.values()) {
                    boolean damaged = state.healthRatio(other) < 1.0F;
                    if (damaged != (other == zone.part())) {
                        failures.add(type.toShortString() + ":" + zone.part().id() + " damaged " + other.id() + "=" + damaged);
                    }
                }
                checked++;
                player.discard();
                mob.discard();
            }
        }
        helper.assertTrue(failures.isEmpty(), "mislocated hits: " + failures);
        RealisticDismemberment.LOGGER.info("Located {} parts on {} creature types", checked, MOBS.size());
        helper.succeed();
    }

    /** Each severable part, one creature at a time: the part and everything below it is gone, one matching piece appears. */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void everySeverablePartOnEveryMob(GameTestHelper helper) {
        List<String> failures = new ArrayList<>();
        AABB area = helper.getBounds().inflate(2);
        DECAPITATED.clear();
        int checked = 0;
        for (EntityType<? extends Mob> type : MOBS) {
            for (BodyPart part : BodyPart.values()) {
                if (!part.severable()) {
                    continue;
                }
                helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area).forEach(DetachedPartEntity::discard);
                Mob mob = spawn(helper, type);
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                mob.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TORCH));
                if (!DismembermentApi.sever(mob, part, null)) {
                    failures.add(type.toShortString() + ":" + part.id() + " could not be severed");
                    mob.discard();
                    continue;
                }
                BodyState state = BodyStates.get(mob);
                for (BodyPart other : BodyPart.values()) {
                    boolean expectMissing = part.withDescendants().contains(other);
                    if (state.isMissing(other) != expectMissing) {
                        failures.add(type.toShortString() + ":" + part.id() + " -> " + other.id() + " missing=" + state.isMissing(other));
                    }
                }
                List<DetachedPartEntity> pieces = helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area);
                if (part == BodyPart.NECK) {
                    // the head leaves the body after the separation animation: checked below
                    if (!pieces.isEmpty()) {
                        failures.add(type.toShortString() + ":neck head spawned instantly, before the separation");
                    }
                } else if (pieces.size() != 1 || pieces.get(0).rootPart() != part || !pieces.get(0).segments().equals(part.withDescendants())) {
                    failures.add(type.toShortString() + ":" + part.id() + " pieces=" + pieces.stream().map(p -> p.rootPart() + "" + p.segments()).toList());
                }
                if (part.kind() == BodyPart.Kind.ARM) {
                    // whichever hand was on that side is empty now, the other hand still holds its item
                    EnumSet<EquipmentSlot> held = EnumSet.noneOf(EquipmentSlot.class);
                    if (!mob.getMainHandItem().isEmpty()) {
                        held.add(EquipmentSlot.MAINHAND);
                    }
                    if (!mob.getOffhandItem().isEmpty()) {
                        held.add(EquipmentSlot.OFFHAND);
                    }
                    if (held.size() != 1) {
                        failures.add(type.toShortString() + ":" + part.id() + " hands holding " + held);
                    }
                }
                if (part == BodyPart.NECK) {
                    DECAPITATED.add(mob);
                } else {
                    mob.discard();
                }
                checked++;
            }
        }
        helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area).forEach(DetachedPartEntity::discard);
        helper.assertTrue(failures.isEmpty(), "sever failures: " + failures);
        RealisticDismemberment.LOGGER.info("Severed {} parts on {} creature types", checked, MOBS.size());
        // every decapitated creature: exactly one head leaves the body after the separation, then it dies normally
        helper.succeedWhen(() -> {
            for (Mob mob : DECAPITATED) {
                long heads = helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, helper.getBounds().inflate(4),
                        p -> p.sourceEntityId() == mob.getId() && p.rootPart() == BodyPart.NECK && p.segments().contains(BodyPart.HEAD)).size();
                helper.assertTrue(heads == 1, mob.getType().toShortString() + " heads: " + heads);
                helper.assertTrue(mob.isRemoved() && mob.getHealth() == 0.0F, mob.getType().toShortString()
                        + " decapitated but health=" + mob.getHealth() + " deathTime=" + mob.deathTime);
            }
        });
    }

    /** Cutting the forearm and then the rest of the arm: two separate pieces, no duplicate, no third cut. */
    @GameTest(template = ARENA, timeoutTicks = 40)
    public static void repeatedDismemberment(GameTestHelper helper) {
        Mob zombie = spawn(helper, EntityType.ZOMBIE);
        AABB area = helper.getBounds().inflate(2);
        helper.assertTrue(DismembermentApi.sever(zombie, BodyPart.LEFT_FOREARM, null), "first cut");
        helper.assertTrue(DismembermentApi.sever(zombie, BodyPart.LEFT_ARM, null), "second cut");
        helper.assertTrue(!DismembermentApi.sever(zombie, BodyPart.LEFT_ARM, null), "the arm is already gone");
        helper.assertTrue(!DismembermentApi.sever(zombie, BodyPart.LEFT_FOREARM, null), "the forearm is already gone");
        List<DetachedPartEntity> pieces = helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, area);
        helper.assertTrue(pieces.size() == 2, "exactly two pieces, found " + pieces.size());
        DetachedPartEntity upper = pieces.stream().filter(p -> p.rootPart() == BodyPart.LEFT_ARM).findFirst().orElseThrow();
        helper.assertTrue(upper.segments().equals(Set.of(BodyPart.LEFT_ARM)), "the second piece is only the upper arm: " + upper.segments());
        // blows aimed where the arm was now reach the torso behind it
        Vec3 z = zombie.position();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.moveTo(z.x + 1.6, z.y, z.z, 0.0F, 0.0F);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(z.x + 0.37, z.y + 1.3, z.z));
        zombie.hurt(player.damageSources().playerAttack(player), 2.0F);
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(state.healthRatio(BodyPart.TORSO) < 1.0F, "the torso behind the missing arm takes the blow");
        helper.succeed();
    }

    /**
     * Crushing the head kills even when the creature still has health left, but only after damage accumulates:
     * a single blow is never enough (no one-shots from head hits).
     */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void headDestructionKills(GameTestHelper helper) {
        DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.set(false);
        Mob zombie = spawn(helper, EntityType.ZOMBIE);
        // plenty of health, so the creature itself survives the blows and only the head can kill it
        zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(200.0);
        zombie.setHealth(200.0F);
        Vec3 z = zombie.position();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        double headY = z.y + 28.0 / 32.0 * zombie.getBbHeight();
        player.moveTo(z.x, headY - player.getEyeHeight(), z.z + 1.6, 180.0F, 0.0F);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(z.x, headY, z.z));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        BodyState state = BodyStates.get(zombie);
        zombie.hurt(player.damageSources().playerAttack(player), 6.0F);
        helper.assertTrue(!state.condition(BodyPart.HEAD).isLost(), "one blow must not destroy the head: " + state.healthRatio(BodyPart.HEAD));
        int blows = 1;
        while (!state.condition(BodyPart.HEAD).isLost() && blows < 40) {
            zombie.invulnerableTime = 0;
            zombie.hurt(player.damageSources().playerAttack(player), 6.0F);
            blows++;
        }
        DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.set(true);
        helper.assertTrue(state.condition(BodyPart.HEAD).isLost(), "the head should finally be destroyed");
        helper.assertTrue(blows >= 2, "the head took " + blows + " blows");
        helper.assertTrue(zombie.getHealth() > 0.0F, "the blows alone were not lethal, health " + zombie.getHealth());
        RealisticDismemberment.LOGGER.info("Head destroyed after {} blows, accumulated head damage {}", blows, state.accumulatedDamage(BodyPart.HEAD));
        helper.succeedWhen(() -> helper.assertTrue(zombie.isRemoved() && zombie.getHealth() == 0.0F,
                "a crushed head is fatal, health=" + zombie.getHealth() + " deathTime=" + zombie.deathTime));
    }
}
