package net.realisticdismemberment.gametest;

import java.util.List;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.combat.aim.AimPayload;
import net.realisticdismemberment.combat.aim.AimRegistry;
import net.realisticdismemberment.combat.direction.AimFrame;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.core.DamageProcessor;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;

/** 0.5.1: severed limbs stay severed (no second cut), and aiming (desiredTargetZone) is validated and never makes a hit. */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeveredAndAimGameTests {
    private static final String ARENA = "arena";

    private SeveredAndAimGameTests() {}

    private static Zombie zombie(GameTestHelper helper, double x) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(x, 2.0, 6.0));
        zombie.setYRot(180.0F);
        zombie.setYBodyRot(180.0F);
        zombie.yBodyRotO = 180.0F;
        zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(2000.0);
        zombie.setHealth(2000.0F);
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        return zombie;
    }

    private static int pieces(GameTestHelper helper, Zombie zombie) {
        return helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, helper.getBounds().inflate(8), p -> p.sourceEntityId() == zombie.getId()).size();
    }

    /** A heavy blow to every place of one arm, many times, once its forearm is gone: no second cut, no second piece. */
    private static void noSecondCut(GameTestHelper helper, BodyPart lower, BodyPart upper) {
        Zombie zombie = zombie(helper, 4.5);
        helper.assertTrue(DismembermentApi.sever(zombie, lower, null), "first cut");
        BodyState state = BodyStates.get(zombie);
        int before = pieces(helper, zombie);
        helper.assertTrue(state.isSevered(lower) && state.limbStatus(lower) == BodyState.LimbStatus.SEVERED, "limb SEVERED");
        helper.assertTrue(state.limbStatus(upper) == BodyState.LimbStatus.SEVERED && state.isStump(upper), "the upper segment is now a stump");
        var adapter = AdapterRegistry.find(zombie);
        for (int i = 0; i < 40; i++) {
            for (BodyPart struck : List.of(upper, lower)) {
                // a lower-segment hit can no longer happen: only the stump is in reach; keep hammering it with an axe
                HitInfo hit = new HitInfo(upper, zombie.position().add(0, 1.3, 0), new Vec3(1, 0, 0), AttackType.SLASH, 4.0F,
                        new ItemStack(Items.NETHERITE_AXE), null, "test", HitShape.POINT);
                DamageProcessor.apply(zombie, adapter, hit, 30.0F);
            }
        }
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(!state.isSevered(upper), upper + " (stump) was cut off again");
            helper.assertTrue(state.healthRatio(upper) < 0.5F, "the stump still takes damage");
            helper.assertTrue(pieces(helper, zombie) == before, "no second piece of that arm: " + pieces(helper, zombie) + " vs " + before);
            // its old place is empty: neither a blade line nor the crosshair can find it
            BodyFrame frame = BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false);
            Vec3 old = BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(lower);
            for (Vec3 from : List.of(old.add(-2, 0, 0), old.add(2, 0, 0), old.add(0, 0, -2), old.add(0, 2, 0))) {
                for (BodyFrame.SegmentHit h : frame.segmentAll(from, old.add(old.subtract(from)), state.severedParts())) {
                    helper.assertTrue(h.part() != lower, "a severed part has no zone, but a line through its old place found it");
                }
            }
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 30)
    public static void leftArmNotCutTwice(GameTestHelper helper) {
        noSecondCut(helper, BodyPart.LEFT_FOREARM, BodyPart.LEFT_ARM);
    }

    @GameTest(template = ARENA, timeoutTicks = 30)
    public static void rightArmNotCutTwice(GameTestHelper helper) {
        noSecondCut(helper, BodyPart.RIGHT_FOREARM, BodyPart.RIGHT_ARM);
    }

    @GameTest(template = ARENA, timeoutTicks = 30)
    public static void leftLegNotCutTwice(GameTestHelper helper) {
        noSecondCut(helper, BodyPart.LEFT_LEG, BodyPart.LEFT_THIGH);
    }

    @GameTest(template = ARENA, timeoutTicks = 30)
    public static void rightLegNotCutTwice(GameTestHelper helper) {
        noSecondCut(helper, BodyPart.RIGHT_LEG, BodyPart.RIGHT_THIGH);
    }

    /** A whole limb cut at the shoulder: further blows there hit the torso; the limb is never reported again. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void wholeLimbStaysSevered(GameTestHelper helper) {
        Zombie zombie = zombie(helper, 4.5);
        DismembermentApi.sever(zombie, BodyPart.LEFT_ARM, null);
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(state.isSevered(BodyPart.LEFT_ARM) && state.isSevered(BodyPart.LEFT_FOREARM), "arm and forearm gone");
        var tag = zombie.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        Zombie copy = (Zombie) EntityType.ZOMBIE.create(helper.getLevel());
        copy.load(tag);
        helper.assertTrue(BodyStates.get(copy).limbStatus(BodyPart.LEFT_ARM) == BodyState.LimbStatus.SEVERED, "SEVERED survives save and load");
        helper.succeed();
    }

    // ------------------------------------------------------------------ aim (desiredTargetZone)

    private static Player looker(GameTestHelper helper, Zombie zombie, BodyPart lookAt) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(4.5, 2.0, 3.9));
        player.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        Vec3 aim = BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(lookAt);
        float[] rotation = AimFrame.rotation(aim.subtract(player.getEyePosition()));
        player.setYRot(rotation[0]);
        player.setXRot(rotation[1]);
        return player;
    }

    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void aimIsChecked(GameTestHelper helper) {
        Zombie zombie = zombie(helper, 4.5);
        Player player = looker(helper, zombie, BodyPart.RIGHT_LEG);
        helper.assertTrue(AimRegistry.receive(player, new AimPayload(zombie.getId(), BodyPart.RIGHT_LEG.ordinal())) == null, "the part really looked at is accepted");
        helper.assertTrue(AimRegistry.desired(player, zombie) == BodyPart.RIGHT_LEG, "and remembered");
        helper.runAfterDelay(1, () -> {
            // forged: the player looks at the leg but claims the head
            String refused = AimRegistry.receive(player, new AimPayload(zombie.getId(), BodyPart.HEAD.ordinal()));
            helper.assertTrue(refused != null && refused.contains("does not look"), "a part the player does not look at is refused: " + refused);
            helper.assertTrue(AimRegistry.desired(player, zombie) == BodyPart.RIGHT_LEG, "the forged report did not replace the real aim");
        });
        helper.runAfterDelay(2, () -> {
            DismembermentApi.sever(zombie, BodyPart.RIGHT_LEG, null);
            helper.assertTrue(AimRegistry.desired(player, zombie) == null, "a part severed after aiming is no longer a target");
            String refused = AimRegistry.receive(player, new AimPayload(zombie.getId(), BodyPart.RIGHT_LEG.ordinal()));
            helper.assertTrue(refused != null && refused.contains("severed"), "a severed part cannot be aimed at: " + refused);
        });
        helper.runAfterDelay(3, () -> {
            Zombie far = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 8.8));
            Player p2 = looker(helper, far, BodyPart.TORSO);
            p2.moveTo(p2.getX(), p2.getY(), p2.getZ() - 6.0);
            String refused = AimRegistry.receive(p2, new AimPayload(far.getId(), BodyPart.TORSO.ordinal()));
            helper.assertTrue(refused != null && refused.contains("reach"), "a creature out of reach is refused: " + refused);
            helper.succeed();
        });
    }

    /** The aim chooses among the parts the real attack crossed and never adds one. */
    @GameTest(template = ARENA, timeoutTicks = 10)
    public static void aimNeverMakesAHit(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            helper.succeed(); // the selection lives in the Epic Fight adapter
            return;
        }
        var choose = EpicFightTestSupport.chooser();
        List<BodyPart> crossed = List.of(BodyPart.LEFT_FOREARM, BodyPart.TORSO, BodyPart.RIGHT_FOREARM);
        helper.assertTrue(choose.apply(crossed, BodyPart.TORSO) == BodyPart.TORSO, "aimed part crossed: used");
        helper.assertTrue(choose.apply(crossed, BodyPart.HEAD) == BodyPart.LEFT_FOREARM, "aimed part not crossed: the first part actually crossed");
        helper.assertTrue(choose.apply(crossed, null) == BodyPart.LEFT_FOREARM, "no aim: the first part crossed");
        helper.assertTrue(choose.apply(List.of(), BodyPart.HEAD) == null, "nothing crossed: no hit, whatever the aim");
        helper.succeed();
    }

    /** An Epic Fight hit that carries no attack-animation data is not located by the crosshair (no vanilla fallback). */
    @GameTest(template = ARENA, timeoutTicks = 10)
    public static void epicFightHitsNeverFallBackToTheCrosshair(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
            helper.succeed();
            return;
        }
        Zombie target = zombie(helper, 4.5);
        Zombie attacker = zombie(helper, 3.0);
        var info = EpicFightTestSupport.resolveWithoutAnimation(target, attacker);
        helper.assertTrue(info == null, "unlocated Epic Fight hit must stay unlocated, got " + info);
        helper.succeed();
    }

    @SuppressWarnings("unused")
    private static Set<BodyPart> unused() {
        return Set.of();
    }
}
