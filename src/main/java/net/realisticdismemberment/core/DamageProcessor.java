package net.realisticdismemberment.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.behavior.HitReactions;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;
import net.realisticdismemberment.integration.CombatIntegration;
import net.realisticdismemberment.anatomy.AnatomyProfile;
import net.realisticdismemberment.anatomy.PartStats;
import net.realisticdismemberment.weapon.WeaponStats;
import net.realisticdismemberment.weapon.WeaponStatsRegistry;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** Applies a resolved hit to a creature's body parts. Server side only. */
public final class DamageProcessor {
    private DamageProcessor() {}

    private record Share(BodyPart part, float fraction) {}

    /** Upper bound of the chance that one blow cuts a part off. */
    public static final double MAX_SEVER_CHANCE = 0.9;

    /**
     * @param dealt health damage actually taken (after armour, enchantments, absorption)
     */
    public static InjuryOutcome apply(LivingEntity target, CreatureAdapter adapter, HitInfo hit, float dealt) {
        return apply(target, adapter, hit, dealt, null);
    }

    /**
     * Applies one hit in four separate steps: part damage, critical damage, the sever check and the actual
     * separation; then killing-blow dismemberment and projectile penetration.
     *
     * @param dealt      health damage actually taken (after armour, enchantments, absorption). The creature's health
     *                   was already reduced by vanilla; body parts have their own health and never reduce it again.
     * @param projectile the projectile that delivered the hit, if any (arrows, bolts, tridents)
     */
    public static InjuryOutcome apply(LivingEntity target, CreatureAdapter adapter, HitInfo hit, float dealt, @Nullable Entity projectile) {
        InjuryOutcome outcome = new InjuryOutcome();
        if (!hit.type().isPhysical() || dealt <= 0.0F || !ParticipationPolicy.participates(target)) {
            return outcome;
        }
        if (net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.realisticdismemberment.api.BodyPartHitEvent(target, hit, dealt)).isCanceled()) {
            return outcome;
        }
        BodyState state = BodyStates.get(target);
        AnatomyProfile anatomy = adapter.anatomy(target);
        state.setProfile(anatomy.id().toString());
        boolean prone = BehaviorController.isProne(target);
        BodyFrame frame = BodyFrame.of(target, adapter.layout(target), prone);
        WeaponStats weapon = projectile != null ? WeaponStatsRegistry.projectile(projectile, target.level())
                : WeaponStatsRegistry.melee(hit.weapon(), target.level());
        float cutting = weapon.cuttingEfficiency();
        AttackType type = hit.type();
        boolean killingBlow = target.isDeadOrDying();

        boolean mayDismember = adapter.supportsDismemberment();
        boolean maySever = mayDismember && DismembermentConfig.SEVERING_ENABLED.get() && ParticipationPolicy.maySever(target);
        float healthMultiplier = DismembermentConfig.PART_HEALTH_MULTIPLIER.get().floatValue();
        float damageMultiplier = DismembermentConfig.PART_DAMAGE_MULTIPLIER.get().floatValue();
        float criticalMultiplier = DismembermentConfig.CRITICAL_THRESHOLD_MULTIPLIER.get().floatValue();

        for (Share share : distribute(target, adapter, hit, state, frame)) {
            BodyPart part = share.part();
            if (state.isMissing(part)) {
                continue;
            }
            PartStats stats = anatomy.statsOrDefault(part);
            float partMax = anatomy.partMaxHealth(target, part, healthMultiplier);
            // 1. part damage: separate from the creature's health, which vanilla already reduced once
            float cutFactor = type == AttackType.SLASH ? 0.6F + 0.4F * cutting : 1.0F;
            float partDamage = dealt * share.fraction() * type.partDamageFactor() * stats.vulnerabilityTo(type)
                    * (1.0F - stats.resistance()) * cutFactor * damageMultiplier;
            state.addAccumulatedDamage(part, partDamage);
            float blowRatio = partDamage / partMax;
            float criticalThreshold = Mth.clamp(stats.criticalThreshold() * criticalMultiplier, 0.0F, 0.95F);
            PartCondition before = state.condition(part);
            state.setHealthRatio(part, state.healthRatio(part) - blowRatio, criticalThreshold);
            outcome.damaged.add(part);
            outcome.partDamageRatio = Math.max(outcome.partDamageRatio, blowRatio);
            if (!mayDismember) {
                continue; // fallback creatures: zones only influence damage and effects
            }
            // 2. critical damage
            boolean critical = state.condition(part) == PartCondition.BROKEN;
            if (critical && before != PartCondition.BROKEN) {
                outcome.broken.add(part);
            }
            // 3. can this blow take it off?  4. separation
            if (critical && maySever && adapter.canSever(target, part) && rollSever(target, hit, type, cutting, stats, blowRatio, before)) {
                sever(target, adapter, state, part, hit, frame, outcome);
            }
        }

        // Mordhau-style finishing blows: the blow that kills cuts the struck limb or head off, or shatters the head
        if (killingBlow && mayDismember && maySever && outcome.severed.isEmpty() && hit.shape() == HitShape.POINT
                && DismembermentConfig.KILLING_BLOW_DISMEMBERMENT.get()) {
            killingBlow(target, adapter, anatomy, state, hit, type, cutting, frame, outcome);
        }

        if (mayDismember && isFatal(adapter, anatomy, state)) {
            outcome.fatal = true;
        }
        if (projectile != null && !outcome.severed.isEmpty()) {
            ProjectilePenetration.afterSever(projectile, target, anatomy.statsOrDefault(outcome.severed.iterator().next()), outcome);
        }

        if (!outcome.isEmpty()) {
            if (outcome.changedFunction()) {
                BehaviorController.refresh(target, adapter, state);
            }
            CombatIntegration.dispatch(target, hit, outcome);
            // reactions run even when an integration reacted: they start the combat states the integration animates
            HitReactions.apply(target, hit, outcome, false);
            EffectDispatcher.send(target, adapter, hit, outcome);
            DismembermentCore.markDirty(target, true);
            if (outcome.fatal && !target.isDeadOrDying()) {
                DismembermentCore.scheduleFatal(target, hit.attacker());
            }
        }
        return outcome;
    }

    /**
     * Whether a critically damaged part comes off with this blow. Needs a heavy enough blow (a share of the part's
     * health in one hit), then a chance that grows with the cutting efficiency of the weapon, the force of the blow
     * and the part's state, and shrinks with the part's sever resistance. Blunt blows practically never cut.
     */
    private static boolean rollSever(LivingEntity target, HitInfo hit, AttackType type, float cutting, PartStats stats, float blowRatio, PartCondition before) {
        if (blowRatio < DismembermentConfig.SEVER_THRESHOLD.get()) {
            return false;
        }
        float weaponFactor = switch (type) {
            case SLASH -> 0.8F * Mth.clamp(cutting, 0.0F, 2.0F);
            case PIERCE -> 0.1F * (1.0F + 2.0F * cutting);
            case BLUNT -> 0.03F;
            default -> type.severFactor() * 0.8F;
        };
        float forceFactor = Mth.clamp(0.75F + 0.25F * hit.force(), 0.75F, 1.5F);
        // an already broken limb hangs by a thread: somewhat easier to take off
        float brokenBonus = before == PartCondition.BROKEN ? 1.2F : 1.0F;
        // never a certainty, whatever the weapon
        double chance = Math.min(MAX_SEVER_CHANCE, DismembermentConfig.SEVER_CHANCE.get() * weaponFactor * forceFactor * brokenBonus / stats.severResistance());
        return target.getRandom().nextFloat() < chance;
    }

    private static void killingBlow(LivingEntity target, CreatureAdapter adapter, AnatomyProfile anatomy, BodyState state, HitInfo hit,
                                    AttackType type, float cutting, BodyFrame frame, InjuryOutcome outcome) {
        BodyPart struck = hit.part();
        if (type == AttackType.SLASH && cutting > 0.0F) {
            // a cut to the head on a killing blow goes through the neck
            BodyPart target0 = struck == BodyPart.HEAD ? BodyPart.NECK : struck;
            if (!adapter.canSever(target, target0) || state.isMissing(target0)) {
                return;
            }
            float chance = DismembermentConfig.KILLING_BLOW_CHANCE.get().floatValue() * Mth.clamp(cutting, 0.0F, 1.5F)
                    / anatomy.statsOrDefault(target0).severResistance();
            if (target.getRandom().nextFloat() < chance) {
                sever(target, adapter, state, target0, hit, frame, outcome);
                outcome.killingBlow = true;
            }
        } else if (type == AttackType.BLUNT && (struck == BodyPart.HEAD || struck == BodyPart.NECK) && hit.force() >= 1.8F
                && !state.isMissing(BodyPart.HEAD)) {
            // a crushing finishing blow shatters the skull: the head is destroyed, nothing flies off
            state.sever(BodyPart.NECK);
            outcome.severed.add(BodyPart.NECK);
            outcome.crushed = true;
            outcome.killingBlow = true;
            dropHeldItems(target, BodyPart.NECK);
        }
    }

    private static boolean isFatal(CreatureAdapter adapter, AnatomyProfile anatomy, BodyState state) {
        if (DismembermentConfig.HEAD_DESTRUCTION_KILLS.get() && anatomy.headLossFatal()) {
            if (adapter.isVital(BodyPart.HEAD) && state.condition(BodyPart.HEAD).isLost()) {
                return true;
            }
            if (adapter.isVital(BodyPart.NECK) && state.condition(BodyPart.NECK).isLost()) {
                return true;
            }
        }
        return DismembermentConfig.TORSO_DESTRUCTION_KILLS.get() && adapter.isVital(BodyPart.TORSO)
                && state.condition(BodyPart.TORSO).isLost();
    }

    /** Cuts off a part and everything attached to it, drops what it held and spawns the physical piece. */
    public static void sever(LivingEntity target, CreatureAdapter adapter, BodyState state, BodyPart part, HitInfo hit,
                             BodyFrame frame, InjuryOutcome outcome) {
        if (!ParticipationPolicy.maySever(target)) {
            return;
        }
        // the piece contains every segment below the cut that was still attached
        Set<BodyPart> pieceSegments = EnumSet.noneOf(BodyPart.class);
        for (BodyPart p : part.withDescendants()) {
            if (!state.isSevered(p)) {
                pieceSegments.add(p);
            }
        }
        state.sever(part);
        outcome.severed.add(part);
        dropHeldItems(target, part);

        if (DismembermentConfig.SPAWN_DETACHED_PARTS.get() && !pieceSegments.isEmpty()) {
            Vec3 origin = frame.zoneCenter(part == BodyPart.NECK ? BodyPart.HEAD : part);
            DetachedPartEntity.spawn(target, adapter, part, pieceSegments, origin, hit);
        }
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.realisticdismemberment.api.PartSeveredEvent(target, part, pieceSegments, hit));
    }

    /** Equipment carried by the lost part falls to the ground. */
    private static void dropHeldItems(LivingEntity target, BodyPart part) {
        List<EquipmentSlot> slots = new ArrayList<>(2);
        if (part.kind() == BodyPart.Kind.ARM) {
            slots.add(handSlot(target, part.side()));
        } else if (part == BodyPart.NECK || part == BodyPart.HEAD) {
            slots.add(EquipmentSlot.HEAD);
        }
        for (EquipmentSlot slot : slots) {
            ItemStack stack = target.getItemBySlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            target.setItemSlot(slot, ItemStack.EMPTY);
            if (target instanceof Player player) {
                player.drop(stack, true, false);
            } else if (target instanceof Mob mob) {
                float chance = mob.getEquipmentDropChance(slot);
                // same rule as vanilla death drops: >1 means a player-given item that always drops
                if (chance > 1.0F || mob.getRandom().nextFloat() < Math.max(chance, 0.25F)) {
                    mob.spawnAtLocation(stack);
                }
            } else {
                target.spawnAtLocation(stack);
            }
        }
    }

    /** The equipment slot held by the hand on the given body side. */
    public static EquipmentSlot handSlot(LivingEntity entity, BodyPart.Side side) {
        HumanoidArm arm = side == BodyPart.Side.LEFT ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        return entity.getMainArm() == arm ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
    }

    private static List<Share> distribute(LivingEntity target, CreatureAdapter adapter, HitInfo hit, BodyState state, BodyFrame frame) {
        List<Share> shares = new ArrayList<>();
        switch (hit.shape()) {
            case POINT -> shares.add(new Share(hit.part(), 1.0F));
            case FALL -> {
                List<BodyPart> legs = new ArrayList<>();
                for (BodyPart leg : new BodyPart[]{BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG}) {
                    if (adapter.layout(target).has(leg) && !state.isMissing(leg)) {
                        legs.add(leg);
                    }
                }
                if (legs.isEmpty()) {
                    shares.add(new Share(BodyPart.TORSO, 1.0F));
                } else {
                    for (BodyPart leg : legs) {
                        shares.add(new Share(leg, 1.0F / legs.size()));
                        BodyPart thigh = leg.parent();
                        if (thigh != null) {
                            shares.add(new Share(thigh, 0.35F / legs.size()));
                        }
                    }
                }
            }
            case BLAST -> {
                // every part takes a share depending on how exposed it is to the blast origin
                Vec3 origin = hit.point().subtract(hit.direction().scale(2.0));
                float total = 0.0F;
                List<Share> raw = new ArrayList<>();
                for (var zone : adapter.layout(target).zones()) {
                    if (state.isMissing(zone.part())) {
                        continue;
                    }
                    double dist = frame.zoneCenter(zone.part()).distanceTo(origin);
                    float weight = (float) (1.0 / (0.5 + dist * dist));
                    raw.add(new Share(zone.part(), weight));
                    total += weight;
                }
                // blasts are spread out: the parts together receive 1.6x the health damage
                for (Share share : raw) {
                    shares.add(new Share(share.part(), share.fraction() / total * 1.6F));
                }
            }
        }
        if (hit.type() == AttackType.EXPLOSIVE && hit.shape() == HitShape.POINT) {
            shares.add(new Share(BodyPart.TORSO, 0.3F));
        }
        return shares;
    }
}
