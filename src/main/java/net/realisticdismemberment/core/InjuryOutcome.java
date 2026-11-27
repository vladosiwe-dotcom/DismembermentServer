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
    public float partDamageRatio;

    public boolean changedFunction() {
        return !this.broken.isEmpty() || !this.severed.isEmpty();
    }

    public boolean isEmpty() {
        return this.damaged.isEmpty() && this.broken.isEmpty() && this.severed.isEmpty() && !this.fatal;
    }
}
