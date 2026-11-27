package net.realisticdismemberment.hit;

/** How the damage of one hit is distributed over the body. */
public enum HitShape {
    /** Single contact point: the whole blow lands on {@link HitInfo#part()}. */
    POINT,
    /** Blast wave: every part facing the origin takes a share, falling off with distance. */
    BLAST,
    /** Landing impact: shared by the lower legs (or the body when the creature has none). */
    FALL
}
