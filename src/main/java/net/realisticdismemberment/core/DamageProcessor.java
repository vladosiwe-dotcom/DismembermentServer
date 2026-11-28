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

/** Applies a resolved hit to a creature's body parts. Server side only. */
public final class DamageProcessor {
    private DamageProcessor() {}

    private record Share(BodyPart part, float fraction) {}

    /**
     * @param dealt health damage actually taken (after armour, enchantments, absorption)
     */
    public static InjuryOutcome apply(LivingEntity target, CreatureAdapter adapter, HitInfo hit, float dealt) {
        InjuryOutcome outcome = new InjuryOutcome();
        if (!hit.type().isPhysical() || dealt <= 0.0F) {
            return outcome;
        }
        if (net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.realisticdismemberment.api.BodyPartHitEvent(target, hit, dealt)).isCanceled()) {
            return outcome;
        }
        BodyState state = BodyStates.get(target);
        boolean prone = BehaviorController.isProne(target);
        BodyFrame frame = BodyFrame.of(target, adapter.layout(target), prone);

        boolean mayDismember = adapter.supportsDismemberment();
        boolean maySever = mayDismember && DismembermentConfig.SEVERING_ENABLED.get()
                && (!(target instanceof Player) || DismembermentConfig.PLAYER_SEVERING.get());

        float maxHealth = Math.max(1.0F, target.getMaxHealth());
        float healthMultiplier = DismembermentConfig.PART_HEALTH_MULTIPLIER.get().floatValue();
        float damageMultiplier = DismembermentConfig.PART_DAMAGE_MULTIPLIER.get().floatValue();

        for (Share share : distribute(target, adapter, hit, state, frame)) {
            BodyPart part = share.part();
            if (state.isMissing(part)) {
                continue;
            }
            float partMax = Math.max(1.0F, maxHealth * part.healthFraction() * healthMultiplier);
            float partDamage = dealt * share.fraction() * hit.type().partDamageFactor() * damageMultiplier;
            float blowRatio = partDamage / partMax;
            PartCondition before = state.condition(part);
            state.setHealthRatio(part, state.healthRatio(part) - blowRatio);
            outcome.damaged.add(part);
            outcome.partDamageRatio = Math.max(outcome.partDamageRatio, blowRatio);

            if (!mayDismember) {
                // fallback creatures: zones only influence damage and effects
                continue;
            }

            if (state.healthRatio(part) <= 0.0F) {
                boolean severs = maySever && adapter.canSever(target, part) && rollSever(target, hit, blowRatio, before);
                if (severs) {
                    sever(target, adapter, state, part, hit, frame, outcome);
                } else if (before != PartCondition.BROKEN) {
                    state.setCondition(part, PartCondition.BROKEN);
                    outcome.broken.add(part);
                }
            }
        }

        if (mayDismember && isFatal(adapter, state)) {
            outcome.fatal = true;
        }

        if (!outcome.isEmpty()) {
            if (outcome.changedFunction()) {
                BehaviorController.refresh(target, adapter, state);
            }
            boolean integrationReacted = CombatIntegration.dispatch(target, hit, outcome);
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

    private static boolean rollSever(LivingEntity target, HitInfo hit, float blowRatio, PartCondition before) {
        if (blowRatio < DismembermentConfig.SEVER_THRESHOLD.get()) {
            return false;
        }
        float forceFactor = Mth.clamp(hit.force(), 0.5F, 2.0F);
        // an already broken limb hangs by a thread: much easier to take off
        float brokenBonus = before == PartCondition.BROKEN ? 1.5F : 1.0F;
        double chance = DismembermentConfig.SEVER_CHANCE.get() * hit.type().severFactor() * forceFactor * brokenBonus;
        return target.getRandom().nextFloat() < chance;
    }

    private static boolean isFatal(CreatureAdapter adapter, BodyState state) {
        if (DismembermentConfig.HEAD_DESTRUCTION_KILLS.get()) {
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
