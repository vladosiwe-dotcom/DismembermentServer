package net.realisticdismemberment.client.combat;

import net.minecraft.Util;

/** Time of the combat animations (client milliseconds). Tests can stop it at a chosen moment to capture a pose. */
public final class AnimClock {
    /** When 0 or more, the animations use this time instead of the real one (visual checks only). */
    public static volatile long override = -1;

    private AnimClock() {}

    public static long now() {
        long o = override;
        return o >= 0 ? o : Util.getMillis();
    }
}
