package net.realisticdismemberment.bodypart;

/**
 * Visible/functional condition of one body segment. Ordered from best to worst. Mapping to the design states:
 * HEALTHY = intact, BRUISED = damaged, WOUNDED = heavily damaged, BROKEN = critically damaged, SEVERED = detached.
 */
public enum PartCondition {
    /** Above the bruise threshold: no gameplay effect. */
    HEALTHY,
    /** Lightly damaged: cosmetic wounds only. */
    BRUISED,
    /** Heavily damaged: the limb works with reduced efficiency. */
    WOUNDED,
    /** Health exhausted but still attached (crushed, broken bone). The limb is useless. */
    BROKEN,
    /** Physically separated from the body. */
    SEVERED;

    private static final PartCondition[] VALUES = values();

    public boolean isLost() {
        return this == BROKEN || this == SEVERED;
    }

    public static PartCondition byIndex(int index) {
        return VALUES[Math.floorMod(index, VALUES.length)];
    }
}
