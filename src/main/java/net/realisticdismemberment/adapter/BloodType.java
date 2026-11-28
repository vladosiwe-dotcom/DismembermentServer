package net.realisticdismemberment.adapter;

/** What comes out of a wound. Chooses particle colours on the client. */
public enum BloodType {
    RED(0.55F, 0.02F, 0.02F),
    /** Rotten, darker blood of the undead. */
    ROTTEN(0.30F, 0.05F, 0.03F),
    /** Drowned and other water-logged corpses. */
    MURKY(0.22F, 0.20F, 0.12F),
    /** Skeletons: bone fragments and dust instead of blood. */
    BONE(0.85F, 0.84F, 0.78F),
    /** Wither skeletons and similar charred bones. */
    ASH(0.16F, 0.16F, 0.16F),
    /** Iron golems and other constructs: metal fragments and sparks. */
    METAL(0.62F, 0.62F, 0.66F),
    /** Snow golems: snow. */
    SNOW(0.96F, 0.97F, 1.0F),
    NONE(0.0F, 0.0F, 0.0F);

    public final float r;
    public final float g;
    public final float b;

    BloodType(float r, float g, float b) {
        this.r = r;
        this.g = g;
        this.b = b;
    }

    public boolean isLiquid() {
        return this == RED || this == ROTTEN || this == MURKY;
    }

    public static BloodType byIndex(int index) {
        BloodType[] values = values();
        return values[Math.floorMod(index, values.length)];
    }
}
