package net.realisticdismemberment.combat.direction;

import net.minecraft.util.Mth;

/**
 * Direction of a directional melee attack, as the weapon moves across the attacker's view. {@code sx} points right,
 * {@code sy} points down (screen convention, matching mouse movement).
 */
public enum AttackDirection {
    LEFT_TO_RIGHT(1, 0),
    RIGHT_TO_LEFT(-1, 0),
    OVERHEAD(0, 1),
    UPPERCUT(0, -1),
    /** From the upper left down to the lower right. */
    DIAGONAL_DOWN_RIGHT(1, 1),
    /** From the upper right down to the lower left. */
    DIAGONAL_DOWN_LEFT(-1, 1),
    /** From the lower left up to the upper right. */
    DIAGONAL_UP_RIGHT(1, -1),
    /** From the lower right up to the upper left. */
    DIAGONAL_UP_LEFT(-1, -1),
    /** Thrust forward. */
    STAB(0, 0);

    private final float sx;
    private final float sy;

    AttackDirection(float sx, float sy) {
        float length = Mth.sqrt(sx * sx + sy * sy);
        this.sx = length > 0.0F ? sx / length : 0.0F;
        this.sy = length > 0.0F ? sy / length : 0.0F;
    }

    /** Unit screen movement: right component. */
    public float sx() {
        return this.sx;
    }

    /** Unit screen movement: down component. */
    public float sy() {
        return this.sy;
    }

    public boolean isStab() {
        return this == STAB;
    }

    public static AttackDirection byIndex(int index) {
        AttackDirection[] values = values();
        return index >= 0 && index < values.length ? values[index] : null;
    }
}
