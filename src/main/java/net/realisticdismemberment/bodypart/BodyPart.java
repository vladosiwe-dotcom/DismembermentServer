package net.realisticdismemberment.bodypart;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * Anatomical segments tracked for every supported creature.
 * <p>
 * Limbs are split in two segments. The upper segment ({@link #LEFT_ARM}, {@link #LEFT_THIGH}) is attached to the
 * torso; severing it removes the whole limb. The lower segment ({@link #LEFT_FOREARM}, {@link #LEFT_LEG}) hangs from
 * the upper one; severing it only removes the lower half. {@link #HEAD} hangs from {@link #NECK}: cutting the neck
 * decapitates.
 */
public enum BodyPart {
    TORSO(null, Side.CENTER, Kind.TORSO, 1.00F, false, true),
    NECK(TORSO, Side.CENTER, Kind.NECK, 0.30F, true, true),
    HEAD(NECK, Side.CENTER, Kind.HEAD, 0.40F, false, true),
    RIGHT_ARM(TORSO, Side.RIGHT, Kind.ARM, 0.40F, true, false),
    RIGHT_FOREARM(RIGHT_ARM, Side.RIGHT, Kind.ARM, 0.30F, true, false),
    LEFT_ARM(TORSO, Side.LEFT, Kind.ARM, 0.40F, true, false),
    LEFT_FOREARM(LEFT_ARM, Side.LEFT, Kind.ARM, 0.30F, true, false),
    RIGHT_THIGH(TORSO, Side.RIGHT, Kind.LEG, 0.50F, true, false),
    RIGHT_LEG(RIGHT_THIGH, Side.RIGHT, Kind.LEG, 0.40F, true, false),
    LEFT_THIGH(TORSO, Side.LEFT, Kind.LEG, 0.50F, true, false),
    LEFT_LEG(LEFT_THIGH, Side.LEFT, Kind.LEG, 0.40F, true, false);

    public enum Side { LEFT, RIGHT, CENTER }

    public enum Kind { HEAD, NECK, TORSO, ARM, LEG }

    private static final BodyPart[] VALUES = values();

    @Nullable
    private final BodyPart parent;
    private final Side side;
    private final Kind kind;
    private final float healthFraction;
    private final boolean severable;
    private final boolean vital;

    BodyPart(@Nullable BodyPart parent, Side side, Kind kind, float healthFraction, boolean severable, boolean vital) {
        this.parent = parent;
        this.side = side;
        this.kind = kind;
        this.healthFraction = healthFraction;
        this.severable = severable;
        this.vital = vital;
    }

    @Nullable
    public BodyPart parent() {
        return this.parent;
    }

    public Side side() {
        return this.side;
    }

    public Kind kind() {
        return this.kind;
    }

    /** Fraction of the creature's max health that this part can absorb before it is destroyed. */
    public float healthFraction() {
        return this.healthFraction;
    }

    /** Whether the segment can physically separate from the body. */
    public boolean severable() {
        return this.severable;
    }

    /** Destroying or separating a vital part kills a creature whose adapter treats it as vital. */
    public boolean vital() {
        return this.vital;
    }

    public boolean isUpperLimb() {
        return this.kind == Kind.ARM || this.kind == Kind.LEG ? this.parent == TORSO : false;
    }

    public boolean isLowerLimb() {
        return (this.kind == Kind.ARM || this.kind == Kind.LEG) && this.parent != TORSO;
    }

    /** All parts that come off together with this one (itself plus every descendant). */
    public Set<BodyPart> withDescendants() {
        EnumSet<BodyPart> set = EnumSet.of(this);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (BodyPart part : VALUES) {
                if (!set.contains(part) && part.parent != null && set.contains(part.parent)) {
                    set.add(part);
                    changed = true;
                }
            }
        }
        return set;
    }

    /** The mirror segment on the other side, or itself for centre parts. */
    public BodyPart opposite() {
        return switch (this) {
            case RIGHT_ARM -> LEFT_ARM;
            case LEFT_ARM -> RIGHT_ARM;
            case RIGHT_FOREARM -> LEFT_FOREARM;
            case LEFT_FOREARM -> RIGHT_FOREARM;
            case RIGHT_THIGH -> LEFT_THIGH;
            case LEFT_THIGH -> RIGHT_THIGH;
            case RIGHT_LEG -> LEFT_LEG;
            case LEFT_LEG -> RIGHT_LEG;
            default -> this;
        };
    }

    public String id() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    public static BodyPart byIndex(int index) {
        return VALUES[Math.floorMod(index, VALUES.length)];
    }

    @Nullable
    public static BodyPart byId(String id) {
        for (BodyPart part : VALUES) {
            if (part.id().equals(id)) {
                return part;
            }
        }
        return null;
    }

    public static int count() {
        return VALUES.length;
    }
}
