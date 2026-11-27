package net.realisticdismemberment.behavior;

import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;

/** Derived functional view of a {@link BodyState}: which hands and legs still work and how well. */
public final class LimbFunction {
    private LimbFunction() {}

    /** The hand exists and the arm holding it is not broken. */
    public static boolean handUsable(BodyState state, BodyPart.Side side) {
        return !state.isDisabled(forearm(side));
    }

    /** The hand still physically exists (it may be broken). */
    public static boolean handPresent(BodyState state, BodyPart.Side side) {
        return !state.isMissing(forearm(side));
    }

    public static boolean armWounded(BodyState state, BodyPart.Side side) {
        BodyPart lower = forearm(side);
        BodyPart upper = lower.parent();
        return state.condition(lower) == PartCondition.WOUNDED || (upper != null && state.condition(upper) == PartCondition.WOUNDED);
    }

    /** 0 for a lost or broken leg, reduced for a wounded one, 1 when healthy. */
    public static float legEfficiency(BodyState state, BodyPart.Side side, float woundedFactor) {
        BodyPart lower = side == BodyPart.Side.LEFT ? BodyPart.LEFT_LEG : BodyPart.RIGHT_LEG;
        if (state.isDisabled(lower)) {
            return 0.0F;
        }
        BodyPart upper = lower.parent();
        boolean wounded = state.condition(lower) == PartCondition.WOUNDED || (upper != null && state.condition(upper) == PartCondition.WOUNDED);
        return wounded ? woundedFactor : 1.0F;
    }

    public static int workingLegs(BodyState state) {
        int legs = 0;
        if (!state.isDisabled(BodyPart.LEFT_LEG)) {
            legs++;
        }
        if (!state.isDisabled(BodyPart.RIGHT_LEG)) {
            legs++;
        }
        return legs;
    }

    public static BodyPart forearm(BodyPart.Side side) {
        return side == BodyPart.Side.LEFT ? BodyPart.LEFT_FOREARM : BodyPart.RIGHT_FOREARM;
    }
}
