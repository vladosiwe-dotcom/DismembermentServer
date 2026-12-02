package net.realisticdismemberment.client.combat;

import net.minecraft.Util;

/** Time of the combat animations (client milliseconds). Tests can stop it at a chosen moment to capture a pose. */
public final class AnimClock {
    /** When 0 or more, the animations use this time instead of the real one (visual checks only). */
    public static volatile long override = -1;

    private AnimClock() {}

    /** Time taken out of the animations by hit-stops. */
    private static long offset;
    private static long frozenAt = -1;
    private static long frozenUntil = -1;

    public static long now() {
        long o = override;
        if (o >= 0) {
            return o;
        }
        long real = Util.getMillis();
        if (frozenUntil >= 0) {
            if (real < frozenUntil) {
                return frozenAt;
            }
            offset += frozenUntil - (frozenAt + offset);
            frozenUntil = -1;
        }
        return real - offset;
    }

    /**
     * A hit-stop: every combat animation holds still for {@code ms}, as fighting games do on a heavy impact, so the
     * moment of a parry is felt. Game logic is not affected (the server keeps its own time).
     */
    public static void hitStop(long ms) {
        if (override >= 0 || frozenUntil >= 0) {
            return;
        }
        long real = Util.getMillis();
        frozenAt = real - offset;
        frozenUntil = real + ms;
    }
}
