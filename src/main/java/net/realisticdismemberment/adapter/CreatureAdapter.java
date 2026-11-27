package net.realisticdismemberment.adapter;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;

/**
 * Describes how one family of creatures is built and how injuries affect it. Adapters are matched by
 * {@link #matches(LivingEntity)} in descending {@link #priority()} order; register new ones through
 * {@link net.realisticdismemberment.api.DismembermentApi#registerAdapter(CreatureAdapter)}.
 * <p>
 * The matching client-side visual description (which model parts make up each segment) is registered
 * separately, keyed by {@link #id()}, so a server never needs client classes.
 */
public interface CreatureAdapter {
    ResourceLocation id();

    /** Higher priorities are tested first. Built-in adapters use 0..100. */
    int priority();

    boolean matches(LivingEntity entity);

    BodyLayout layout(LivingEntity entity);

    /** Whether the given segment may ever be cut off for this creature. */
    default boolean canSever(LivingEntity entity, BodyPart part) {
        return part.severable() && this.layout(entity).has(part);
    }

    /** Losing a vital part kills the creature. */
    default boolean isVital(BodyPart part) {
        return part.vital();
    }

    /** Whether the creature keeps attacking (biting, headbutting) after losing both arms. */
    default boolean canAttackWithoutArms() {
        return false;
    }

    /** Whether the creature can drag itself along after losing both legs. */
    default boolean canCrawl() {
        return true;
    }

    BloodType bloodType(LivingEntity entity);

    /** False for fallback adapters: zones affect damage only, the creature model is never modified. */
    default boolean supportsDismemberment() {
        return true;
    }
}
