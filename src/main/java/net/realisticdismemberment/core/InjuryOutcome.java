package net.realisticdismemberment.core;

import java.util.EnumSet;
import java.util.Set;
import net.realisticdismemberment.bodypart.BodyPart;

/** What one hit did to the body; consumed by behaviour, reactions and effects. */
public final class InjuryOutcome {
    public final Set<BodyPart> damaged = EnumSet.noneOf(BodyPart.class);
    public final Set<BodyPart> broken = EnumSet.noneOf(BodyPart.class);
    /** Root parts that were cut off by this hit (each spawns one detached piece). */
    public final Set<BodyPart> severed = EnumSet.noneOf(BodyPart.class);
    public boolean fatal;
    /** Dismemberment happened on the blow that killed the creature. */
    public boolean killingBlow;
    /** The head was shattered by a crushing killing blow (no detached piece). */
    public boolean crushed;
    /** A projectile passed through the severed part and kept flying. */
    public boolean penetrated;
    /** The neck was cut: the head separation sequence started. */
    public boolean decapitation;
    /** The hit was delivered by a projectile. */
    public boolean projectile;
    public float partDamageRatio;

    public boolean changedFunction() {
        return !this.broken.isEmpty() || !this.severed.isEmpty();
    }

    public boolean isEmpty() {
        return this.damaged.isEmpty() && this.broken.isEmpty() && this.severed.isEmpty() && !this.fatal;
    }
}
