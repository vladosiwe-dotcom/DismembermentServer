package net.realisticdismemberment.combat;

/**
 * Combat states derived from injuries and heavy blows. Timed states ({@link #STAGGER}, {@link #KNOCKDOWN}) are
 * started by hits; the others follow the body state.
 */
public enum CombatState {
    /** Rocked by a heavy blow: barely moves, cannot attack, current action interrupted. Timed. */
    STAGGER,
    /** Thrown to the ground: lies prone, cannot attack, gets up when the timer ends (unless it cannot stand). Timed. */
    KNOCKDOWN,
    /** No working legs: lies prone and drags itself with its arms. Permanent until the legs work again. */
    CRAWLING,
    /** Head, neck or torso badly hurt, or very low health: slower, weaker, bleeding. */
    CRITICAL_INJURY,
    /** At least one limb is broken or missing. */
    DISABLED_LIMB;

    public int bit() {
        return 1 << this.ordinal();
    }
}
