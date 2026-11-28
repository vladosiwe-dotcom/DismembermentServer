package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.BodyPartHitEvent;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.weapon.WeaponStatsRegistry;

/** Damage accounting, weapons (material, Sharpness, wear, cutting efficiency) and projectile penetration. */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatMechanicsGameTests {
    private static final String ARENA = "arena";

    /** Every damage application (Post) and every located hit, per target. */
    private static final Map<LivingEntity, List<Float>> DAMAGE = new ConcurrentHashMap<>();
    private static final Map<LivingEntity, List<UUID>> HIT_BY = new ConcurrentHashMap<>();
    private static final Map<LivingEntity, Integer> LOCATED = new ConcurrentHashMap<>();
    private static boolean listening;

    private CombatMechanicsGameTests() {}

    private static void listen() {
        if (listening) {
            return;
        }
        listening = true;
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> {
            DAMAGE.computeIfAbsent(e.getEntity(), k -> new CopyOnWriteArrayList<>()).add(e.getNewDamage());
            Entity direct = e.getSource().getDirectEntity();
            if (direct instanceof Projectile) {
                HIT_BY.computeIfAbsent(e.getEntity(), k -> new CopyOnWriteArrayList<>()).add(direct.getUUID());
            }
        });
        NeoForge.EVENT_BUS.addListener((BodyPartHitEvent e) -> LOCATED.merge(e.getEntity(), 1, Integer::sum));
    }

    private static Zombie zombie(GameTestHelper helper, double x, double z) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(x, 2.0, z));
        zombie.setYRot(0.0F);
        zombie.setYBodyRot(0.0F);
        zombie.yBodyRotO = 0.0F;
        zombie.setYHeadRot(0.0F);
        return zombie;
    }

    private static Player swordsman(GameTestHelper helper, Item weapon) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(weapon));
        return player;
    }

    private static void aim(Player player, Vec3 target, Vec3 fromDirection) {
        Vec3 eye = target.add(fromDirection.normalize().scale(1.6));
        player.moveTo(eye.x, eye.y - player.getEyeHeight(), eye.z, 0.0F, 0.0F);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target);
    }

    // ------------------------------------------------------------------ A. damage

    /**
     * The creature's health drops exactly by vanilla's damage after armour (zone multipliers off), once per hit;
     * body-part damage never takes health a second time.
     */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void noDoubleDamage(GameTestHelper helper) {
        listen();
        boolean zones = DismembermentConfig.ZONE_DAMAGE_MULTIPLIERS.get();
        DismembermentConfig.ZONE_DAMAGE_MULTIPLIERS.set(false);
        try {
            Zombie zombie = zombie(helper, 4.5, 4.5);
            Player player = swordsman(helper, Items.IRON_SWORD);
            aim(player, BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.TORSO), new Vec3(0, 0, 1));
            DAMAGE.remove(zombie);
            LOCATED.remove(zombie);
            DamageSource source = player.damageSources().playerAttack(player);
            float expected = CombatRules.getDamageAfterAbsorb(zombie, 5.0F, source, zombie.getArmorValue(),
                    (float) zombie.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            float before = zombie.getHealth();
            zombie.hurt(source, 5.0F);
            float lost = before - zombie.getHealth();
            helper.assertTrue(Math.abs(lost - expected) < 1.0E-3F, "health lost " + lost + ", vanilla expects " + expected);
            helper.assertTrue(DAMAGE.get(zombie).size() == 1, "damage applied " + DAMAGE.get(zombie).size() + " times");
            helper.assertTrue(LOCATED.getOrDefault(zombie, 0) == 1, "hit located " + LOCATED.getOrDefault(zombie, 0) + " times");
            helper.assertTrue(BodyStates.get(zombie).healthRatio(BodyPart.TORSO) < 1.0F, "the torso took part damage");
        } finally {
            DismembermentConfig.ZONE_DAMAGE_MULTIPLIERS.set(zones);
        }
        helper.succeed();
    }

    /** Several blows on the same part accumulate; the part's condition only gets worse. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void damageAccumulates(GameTestHelper helper) {
        DismembermentConfig.SEVER_CHANCE.set(0.0);
        Zombie zombie = zombie(helper, 4.5, 4.5);
        zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
        zombie.setHealth(100.0F);
        Player player = swordsman(helper, Items.IRON_SWORD);
        aim(player, BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.LEFT_THIGH), new Vec3(1, 0, 0));
        BodyState state = BodyStates.get(zombie);
        float lastRatio = 1.0F;
        float lastAccumulated = 0.0F;
        List<String> trace = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            zombie.invulnerableTime = 0;
            zombie.hurt(player.damageSources().playerAttack(player), 3.0F);
            float ratio = state.healthRatio(BodyPart.LEFT_THIGH);
            float accumulated = state.accumulatedDamage(BodyPart.LEFT_THIGH);
            trace.add(String.format("%.2f/%s/%.1f", ratio, state.condition(BodyPart.LEFT_THIGH), accumulated));
            helper.assertTrue(ratio < lastRatio || ratio == 0.0F, "health must decrease: " + trace);
            helper.assertTrue(accumulated > lastAccumulated, "damage must accumulate: " + trace);
            lastRatio = ratio;
            lastAccumulated = accumulated;
        }
        helper.assertTrue(!state.isSevered(BodyPart.LEFT_THIGH), "no sever with zero chance");
        DismembermentConfig.SEVER_CHANCE.set(0.85);
        RealisticDismemberment.LOGGER.info("Accumulation trace (ratio/condition/accumulated): {}", trace);
        helper.succeed();
    }

    /** A full-power netherite sword blow to the head of a zombie wounds it but does not destroy the head. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void noOneShotHeadKill(GameTestHelper helper) {
        boolean killing = DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.get();
        Zombie zombie = zombie(helper, 4.5, 4.5);
        Player player = swordsman(helper, Items.NETHERITE_SWORD);
        aim(player, BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.HEAD), new Vec3(0, 0.2, 1));
        zombie.hurt(player.damageSources().playerAttack(player), 8.0F); // netherite sword base damage
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(state.healthRatio(BodyPart.HEAD) < 1.0F, "the head was hit");
        helper.assertTrue(!state.condition(BodyPart.HEAD).isLost(), "one blow must not destroy the head: " + state.condition(BodyPart.HEAD));
        helper.assertTrue(zombie.getHealth() > 0.0F, "the zombie survives one blow");
        DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.set(killing);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(zombie.isAlive(), "no delayed death either");
            helper.succeed();
        });
    }

    /** A killing cut to the neck decapitates (Mordhau-style finishing blow), with a detached head. */
    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void killingBlowDecapitates(GameTestHelper helper) {
        double chance = DismembermentConfig.KILLING_BLOW_CHANCE.get();
        DismembermentConfig.KILLING_BLOW_CHANCE.set(1.0);
        Zombie zombie = zombie(helper, 4.5, 4.5);
        zombie.setHealth(2.0F);
        Player player = swordsman(helper, Items.DIAMOND_AXE);
        aim(player, BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.NECK), new Vec3(0, 0, 1));
        zombie.hurt(player.damageSources().playerAttack(player), 9.0F);
        DismembermentConfig.KILLING_BLOW_CHANCE.set(chance);
        BodyState state = BodyStates.get(zombie);
        helper.assertTrue(state.isSevered(BodyPart.NECK) && state.isMissing(BodyPart.HEAD), "decapitated: " + state.condition(BodyPart.NECK));
        helper.succeedWhen(() -> helper.assertTrue(zombie.isRemoved(), "dies normally"));
    }

    // ------------------------------------------------------------------ C. weapons

    private static ItemStack enchanted(Item item, int sharpness, GameTestHelper helper) {
        ItemStack stack = new ItemStack(item);
        if (sharpness > 0) {
            Holder<Enchantment> holder = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
            stack.enchant(holder, sharpness);
        }
        return stack;
    }

    /** Cutting efficiency follows material, Sharpness and wear, and is not the same thing as damage. */
    @GameTest(template = ARENA, timeoutTicks = 20)
    public static void weaponEfficiencyModel(GameTestHelper helper) {
        var level = helper.getLevel();
        Item[] swords = {Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD};
        float previous = 0.0F;
        List<String> report = new ArrayList<>();
        for (Item sword : swords) {
            float e = WeaponStatsRegistry.melee(new ItemStack(sword), level).cuttingEfficiency();
            report.add(sword + "=" + e);
            helper.assertTrue(e > previous, "better material must cut better: " + report);
            previous = e;
        }
        float ironSword = WeaponStatsRegistry.melee(new ItemStack(Items.IRON_SWORD), level).cuttingEfficiency();
        float ironAxe = WeaponStatsRegistry.melee(new ItemStack(Items.IRON_AXE), level).cuttingEfficiency();
        helper.assertTrue(ironAxe > ironSword, "an axe chops limbs better than a sword of the same material");
        float sharpPrev = ironSword;
        for (int lvl = 1; lvl <= 5; lvl++) {
            float e = WeaponStatsRegistry.melee(enchanted(Items.IRON_SWORD, lvl, helper), level).cuttingEfficiency();
            helper.assertTrue(e > sharpPrev, "Sharpness " + lvl + " must improve the edge");
            sharpPrev = e;
        }
        helper.assertTrue(sharpPrev < ironSword * 1.5F, "Sharpness V is a bonus, not a guarantee: " + sharpPrev);
        ItemStack worn = new ItemStack(Items.IRON_SWORD);
        worn.setDamageValue(worn.getMaxDamage() - 1);
        float wornE = WeaponStatsRegistry.melee(worn, level).cuttingEfficiency();
        helper.assertTrue(wornE < ironSword && wornE > 0.0F, "a worn edge cuts worse: " + wornE + " vs " + ironSword);
        helper.assertTrue(WeaponStatsRegistry.melee(new ItemStack(Items.MACE), level).cuttingEfficiency() == 0.0F, "a mace has no edge");
        helper.assertTrue(WeaponStatsRegistry.melee(new ItemStack(Items.MACE), level).type() == net.realisticdismemberment.hit.AttackType.BLUNT, "mace is blunt");
        helper.assertTrue(WeaponStatsRegistry.melee(new ItemStack(Items.TRIDENT), level).type() == net.realisticdismemberment.hit.AttackType.PIERCE, "trident pierces");
        RealisticDismemberment.LOGGER.info("Cutting efficiency: {}, iron axe {}, iron sword sharpness V {}, worn iron sword {}", report, ironAxe, sharpPrev, wornE);
        helper.succeed();
    }

    /**
     * Measured in play: the same critical blow to a critically damaged arm, repeated many times. Better weapons cut
     * limbs off more often; a blunt weapon practically never does; nothing is guaranteed.
     */
    @GameTest(template = ARENA, timeoutTicks = 100)
    public static void severRatesFollowWeapons(GameTestHelper helper) {
        double chance = DismembermentConfig.SEVER_CHANCE.get();
        DismembermentConfig.SEVER_CHANCE.set(0.4);
        Map<String, Integer> rates = new java.util.LinkedHashMap<>();
        Object[][] weapons = {{"wooden_sword", new ItemStack(Items.WOODEN_SWORD)}, {"iron_sword", new ItemStack(Items.IRON_SWORD)},
                {"netherite_axe", new ItemStack(Items.NETHERITE_AXE)}, {"iron_sword_sharp5", enchanted(Items.IRON_SWORD, 5, helper)},
                {"mace", new ItemStack(Items.MACE)}};
        int trials = 120;
        for (Object[] w : weapons) {
            int severed = 0;
            for (int i = 0; i < trials; i++) {
                Zombie zombie = zombie(helper, 4.5, 4.5);
                BodyState state = BodyStates.get(zombie);
                state.setHealthRatio(BodyPart.RIGHT_ARM, 0.1F, 0.2F); // critically damaged already
                Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                player.setItemInHand(InteractionHand.MAIN_HAND, ((ItemStack) w[1]).copy());
                aim(player, BodyFrame.of(zombie, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.RIGHT_ARM), new Vec3(-1, 0, 0));
                zombie.hurt(player.damageSources().playerAttack(player), 7.0F); // same blow for every weapon
                if (state.isSevered(BodyPart.RIGHT_ARM)) {
                    severed++;
                }
                zombie.discard();
                player.discard();
                // keep the global detached-part limit free for the other tests
                helper.getLevel().getEntitiesOfClass(net.realisticdismemberment.detached.DetachedPartEntity.class, helper.getBounds().inflate(2))
                        .forEach(Entity::discard);
            }
            rates.put((String) w[0], severed);
        }
        DismembermentConfig.SEVER_CHANCE.set(chance);
        RealisticDismemberment.LOGGER.info("Severs out of {} identical blows: {}", trials, rates);
        helper.assertTrue(rates.get("wooden_sword") < rates.get("iron_sword"), "iron cuts more often than wood: " + rates);
        helper.assertTrue(rates.get("iron_sword") < rates.get("netherite_axe"), "a netherite axe cuts more often than an iron sword: " + rates);
        helper.assertTrue(rates.get("iron_sword") < rates.get("iron_sword_sharp5"), "Sharpness V cuts more often: " + rates);
        helper.assertTrue(rates.get("mace") < trials / 10, "a mace almost never cuts: " + rates);
        helper.assertTrue(rates.get("netherite_axe") < trials, "even the best weapon is not guaranteed: " + rates);
        helper.getLevel().getEntitiesOfClass(net.realisticdismemberment.detached.DetachedPartEntity.class,
                helper.getBounds().inflate(2)).forEach(Entity::discard);
        helper.succeed();
    }

    // ------------------------------------------------------------------ D. projectiles

    private enum Shot { ARROW, SPECTRAL, BOLT, TRIDENT }

    private static Projectile shoot(GameTestHelper helper, Shot shot, Vec3 from, Vec3 velocity) {
        var level = helper.getLevel();
        Projectile projectile = switch (shot) {
            // (thrown tridents keep their item; they are not picked up in tests)
            case ARROW -> new Arrow(level, from.x, from.y, from.z, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
            case SPECTRAL -> new SpectralArrow(level, from.x, from.y, from.z, new ItemStack(Items.SPECTRAL_ARROW), new ItemStack(Items.BOW));
            case BOLT -> new Arrow(level, from.x, from.y, from.z, new ItemStack(Items.ARROW), new ItemStack(Items.CROSSBOW));
            case TRIDENT -> new ThrownTrident(level, from.x, from.y, from.z, new ItemStack(Items.TRIDENT));
        };
        if (projectile instanceof AbstractArrow arrow) {
            arrow.setBaseDamage(shot == Shot.TRIDENT ? arrow.getBaseDamage() : 3.0);
        }
        projectile.setDeltaMovement(velocity);
        projectile.setNoGravity(true);
        level.addFreshEntity(projectile);
        return projectile;
    }

    /**
     * A projectile hits the arm of the first zombie, cuts it off and the very same projectile flies on into a second
     * zombie behind. Repeated with fresh zombies until a cut happens (severing is never guaranteed).
     */
    private static void penetration(GameTestHelper helper, Shot shot) {
        listen();
        int attempt = 0;
        record Attempt(Zombie first, Zombie second, Projectile projectile) {}
        Attempt[] current = new Attempt[1];
        Runnable fire = () -> {
            helper.getLevel().getEntitiesOfClass(Entity.class, helper.getBounds().inflate(2),
                    e -> e instanceof Zombie || e instanceof Projectile || e instanceof net.realisticdismemberment.detached.DetachedPartEntity).forEach(Entity::discard);
            Zombie first = zombie(helper, 4.5, 4.5);
            // the arm is critically damaged already, so the projectile can cut it off
            BodyStates.get(first).setHealthRatio(BodyPart.RIGHT_ARM, 0.15F, 0.2F);
            Vec3 arm = BodyFrame.of(first, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.RIGHT_ARM);
            // the first zombie faces +Z, its right arm is on -X; shoot from -X towards +X, second zombie further on +X
            Zombie second = zombie(helper, 7.5, arm.z - helper.absoluteVec(Vec3.ZERO).z);
            Projectile projectile = shoot(helper, shot, arm.add(-2.5, 0, 0), new Vec3(3.0, 0, 0));
            current[0] = new Attempt(first, second, projectile);
        };
        fire.run();
        int[] attempts = {1};
        int[] waited = {0};
        helper.onEachTick(() -> {
            Attempt a = current[0];
            if (a == null) {
                return;
            }
            boolean cut = BodyStates.get(a.first()).isSevered(BodyPart.RIGHT_ARM);
            List<UUID> secondHits = HIT_BY.getOrDefault(a.second(), List.of());
            if (cut && secondHits.contains(a.projectile().getUUID())) {
                List<UUID> firstHits = HIT_BY.getOrDefault(a.first(), List.of());
                helper.assertTrue(firstHits.contains(a.projectile().getUUID()), "the first zombie was hit by the same projectile");
                helper.assertTrue(firstHits.size() == 1, "the first zombie was hit once, not every tick: " + firstHits.size());
                RealisticDismemberment.LOGGER.info("{} cut the arm off and flew on into the next zombie (attempt {})", shot, attempts[0]);
                current[0] = null;
                helper.succeed();
                return;
            }
            if (cut && a.projectile() instanceof ThrownTrident t && waited[0] < 6) {
                RealisticDismemberment.LOGGER.info("trident t={} pos={} v={} dealt={} removed={} second={}", waited[0], t.position(), t.getDeltaMovement(),
                        t.dealtDamage, t.isRemoved(), a.second().position());
            }
            if (++waited[0] > 30 || (!cut && a.projectile().isRemoved())) {
                if (cut && waited[0] > 30) {
                    helper.fail(shot + " cut the arm but the same projectile never reached the second zombie, hits=" + secondHits);
                }
                if (attempts[0]++ >= 25) {
                    helper.fail(shot + " never cut the arm in 25 attempts");
                }
                waited[0] = 0;
                fire.run();
            }
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "projectiles_arrow")
    public static void arrowPenetrates(GameTestHelper helper) {
        penetration(helper, Shot.ARROW);
    }

    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "projectiles_spectral")
    public static void spectralArrowPenetrates(GameTestHelper helper) {
        penetration(helper, Shot.SPECTRAL);
    }

    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "projectiles_bolt")
    public static void crossbowBoltPenetrates(GameTestHelper helper) {
        penetration(helper, Shot.BOLT);
    }

    @GameTest(template = ARENA, timeoutTicks = 1200, batch = "projectiles_trident")
    public static void tridentPenetrates(GameTestHelper helper) {
        penetration(helper, Shot.TRIDENT);
    }

    /** A projectile that does not cut anything behaves exactly like vanilla: it stops in the first creature. */
    @GameTest(template = ARENA, timeoutTicks = 60, batch = "projectiles_plain")
    public static void projectileWithoutSeverStops(GameTestHelper helper) {
        listen();
        Zombie first = zombie(helper, 4.5, 4.5);
        Vec3 torso = BodyFrame.of(first, BodyLayout.BIPED_ARMS_FORWARD, false).zoneCenter(BodyPart.TORSO);
        Zombie second = zombie(helper, 4.5, 7.5);
        Projectile arrow = shoot(helper, Shot.ARROW, torso.add(0, 0, -2.5), new Vec3(0, 0, 3.0));
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(HIT_BY.getOrDefault(first, List.of()).contains(arrow.getUUID()), "the first zombie was hit");
            helper.assertTrue(!HIT_BY.getOrDefault(second, List.of()).contains(arrow.getUUID()), "the arrow must not pass through a torso");
            helper.assertTrue(arrow.isRemoved(), "a normal hit consumes the arrow as in vanilla");
            helper.succeed();
        });
    }
}
