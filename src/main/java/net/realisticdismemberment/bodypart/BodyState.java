package net.realisticdismemberment.bodypart;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.util.Mth;

/**
 * Per-entity health and condition of every {@link BodyPart}. Server-authoritative: the server mutates it and
 * pushes snapshots to tracking clients; clients only read it for rendering.
 * <p>
 * Part health is stored as a ratio (0..1) of the part's maximum so that it stays valid when the creature's max
 * health changes (attributes, difficulty, other mods).
 */
public final class BodyState {
    public static final float BRUISED_BELOW = 0.75F;
    public static final float WOUNDED_BELOW = 0.40F;
    /** A broken (but attached) part is considered usable again once healed above this ratio. */
    public static final float BROKEN_RECOVERS_ABOVE = 0.35F;

    public static final Codec<BodyState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.FLOAT.listOf().fieldOf("health").forGetter(s -> {
                Float[] boxed = new Float[s.health.length];
                for (int i = 0; i < boxed.length; i++) {
                    boxed[i] = s.health[i];
                }
                return List.of(boxed);
            }),
            Codec.INT.listOf().fieldOf("condition").forGetter(s -> Arrays.stream(s.condition).boxed().toList()),
            Codec.INT.optionalFieldOf("revision", 0).forGetter(s -> s.revision),
            Codec.FLOAT.listOf().optionalFieldOf("accumulated", List.of()).forGetter(s -> {
                Float[] boxed = new Float[s.accumulated.length];
                for (int i = 0; i < boxed.length; i++) {
                    boxed[i] = s.accumulated[i];
                }
                return List.of(boxed);
            }),
            Codec.STRING.optionalFieldOf("profile", "").forGetter(s -> s.profile),
            Codec.INT.listOf().optionalFieldOf("stuck", List.of()).forGetter(s -> {
                Integer[] boxed = new Integer[s.stuck.length];
                for (int i = 0; i < boxed.length; i++) {
                    boxed[i] = (int) s.stuck[i];
                }
                return List.of(boxed);
            })
    ).apply(instance, BodyState::fromLists));

    private final float[] health = new float[BodyPart.count()];
    private final int[] condition = new int[BodyPart.count()];
    /** Total part damage (health points) ever taken by each part; never reduced by healing. Server only. */
    private final float[] accumulated = new float[BodyPart.count()];
    /** Projectiles stuck in each part (rendered where they actually hit). */
    private final byte[] stuck = new byte[BodyPart.count()];
    public static final int MAX_STUCK_PER_PART = 8;
    /** Id of the anatomy profile the state was built with (saved so reloads keep the same profile). */
    private String profile = "";
    /** Incremented on every change; lets the client renderer and the network layer skip redundant work. */
    private int revision;

    public BodyState() {
        Arrays.fill(this.health, 1.0F);
    }

    private static BodyState fromLists(List<Float> health, List<Integer> condition, int revision, List<Float> accumulated, String profile,
                                       List<Integer> stuck) {
        BodyState state = new BodyState();
        for (int i = 0; i < Math.min(stuck.size(), state.stuck.length); i++) {
            state.stuck[i] = (byte) Mth.clamp(stuck.get(i), 0, MAX_STUCK_PER_PART);
        }
        for (int i = 0; i < Math.min(accumulated.size(), state.accumulated.length); i++) {
            state.accumulated[i] = Math.max(0.0F, accumulated.get(i));
        }
        state.profile = profile;
        for (int i = 0; i < Math.min(health.size(), state.health.length); i++) {
            state.health[i] = Mth.clamp(health.get(i), 0.0F, 1.0F);
        }
        for (int i = 0; i < Math.min(condition.size(), state.condition.length); i++) {
            state.condition[i] = Mth.clamp(condition.get(i), 0, PartCondition.values().length - 1);
        }
        state.revision = revision;
        return state;
    }

    public float healthRatio(BodyPart part) {
        return this.health[part.ordinal()];
    }

    public PartCondition condition(BodyPart part) {
        return PartCondition.byIndex(this.condition[part.ordinal()]);
    }

    public int stuck(BodyPart part) {
        return this.stuck[part.ordinal()];
    }

    public int totalStuck() {
        int total = 0;
        for (byte b : this.stuck) {
            total += b;
        }
        return total;
    }

    public void addStuck(BodyPart part) {
        int i = part.ordinal();
        if (this.stuck[i] < MAX_STUCK_PER_PART) {
            this.stuck[i]++;
            this.revision++;
        }
    }

    /** Removes the stuck projectiles of a part; returns how many there were. */
    public int clearStuck(BodyPart part) {
        int i = part.ordinal();
        int had = this.stuck[i];
        if (had > 0) {
            this.stuck[i] = 0;
            this.revision++;
        }
        return had;
    }

    /** Removes stuck projectiles (most loaded parts first) until at most {@code max} remain. */
    public void trimStuck(int max) {
        while (this.totalStuck() > Math.max(0, max)) {
            int best = 0;
            for (int i = 1; i < this.stuck.length; i++) {
                if (this.stuck[i] > this.stuck[best]) {
                    best = i;
                }
            }
            this.stuck[best]--;
            this.revision++;
        }
    }

    public float accumulatedDamage(BodyPart part) {
        return this.accumulated[part.ordinal()];
    }

    public void addAccumulatedDamage(BodyPart part, float damage) {
        this.accumulated[part.ordinal()] += Math.max(0.0F, damage);
    }

    public String profile() {
        return this.profile;
    }

    public void setProfile(String profile) {
        this.profile = profile == null ? "" : profile;
    }

    public boolean isSevered(BodyPart part) {
        return this.condition(part) == PartCondition.SEVERED;
    }

    /** True if this part or any ancestor has been cut off. */
    public boolean isMissing(BodyPart part) {
        for (BodyPart p = part; p != null; p = p.parent()) {
            if (this.isSevered(p)) {
                return true;
            }
        }
        return false;
    }

    /** The part cannot be used: missing, or broken. */
    public boolean isDisabled(BodyPart part) {
        for (BodyPart p = part; p != null; p = p.parent()) {
            if (this.condition(p).isLost()) {
                return true;
            }
        }
        return false;
    }

    public boolean isPristine() {
        for (int i = 0; i < this.health.length; i++) {
            if (this.health[i] < 1.0F || this.condition[i] != 0 || this.stuck[i] != 0) {
                return false;
            }
        }
        return true;
    }

    public Set<BodyPart> severedParts() {
        EnumSet<BodyPart> set = EnumSet.noneOf(BodyPart.class);
        for (BodyPart part : BodyPart.values()) {
            if (this.isSevered(part)) {
                set.add(part);
            }
        }
        return set;
    }

    /** Sets the health ratio and re-derives the condition (never downgrades SEVERED/BROKEN implicitly). */
    public void setHealthRatio(BodyPart part, float ratio) {
        this.setHealthRatio(part, ratio, 0.0F);
    }

    /**
     * Sets the health ratio and re-derives the condition. At or below {@code criticalThreshold} the part becomes
     * {@link PartCondition#BROKEN} (critically damaged); a broken part recovers only above
     * {@code max(criticalThreshold, BROKEN_RECOVERS_ABOVE)}.
     */
    public void setHealthRatio(BodyPart part, float ratio, float criticalThreshold) {
        int i = part.ordinal();
        float clamped = Mth.clamp(ratio, 0.0F, 1.0F);
        PartCondition current = this.condition(part);
        PartCondition next = current;
        if (current != PartCondition.SEVERED) {
            if (current == PartCondition.BROKEN && clamped <= Math.max(criticalThreshold, BROKEN_RECOVERS_ABOVE)) {
                next = PartCondition.BROKEN;
            } else if (clamped <= Math.max(0.0F, criticalThreshold)) {
                next = PartCondition.BROKEN;
            } else if (clamped < WOUNDED_BELOW) {
                next = PartCondition.WOUNDED;
            } else if (clamped < BRUISED_BELOW) {
                next = PartCondition.BRUISED;
            } else {
                next = PartCondition.HEALTHY;
            }
        }
        if (this.health[i] != clamped || next != current) {
            this.health[i] = clamped;
            this.condition[i] = next.ordinal();
            this.revision++;
        }
    }

    public void setCondition(BodyPart part, PartCondition newCondition) {
        int i = part.ordinal();
        if (this.condition[i] != newCondition.ordinal()) {
            this.condition[i] = newCondition.ordinal();
            if (newCondition.isLost()) {
                this.health[i] = 0.0F;
            }
            this.revision++;
        }
    }

    /** Marks the part and everything hanging from it as severed. */
    public void sever(BodyPart part) {
        for (BodyPart p : part.withDescendants()) {
            this.setCondition(p, PartCondition.SEVERED);
        }
    }

    public void reset() {
        Arrays.fill(this.health, 1.0F);
        Arrays.fill(this.condition, 0);
        Arrays.fill(this.accumulated, 0.0F);
        Arrays.fill(this.stuck, (byte) 0);
        this.revision++;
    }

    public int revision() {
        return this.revision;
    }

    public void copyFrom(BodyState other) {
        System.arraycopy(other.health, 0, this.health, 0, this.health.length);
        System.arraycopy(other.condition, 0, this.condition, 0, this.condition.length);
        System.arraycopy(other.accumulated, 0, this.accumulated, 0, this.accumulated.length);
        System.arraycopy(other.stuck, 0, this.stuck, 0, this.stuck.length);
        this.profile = other.profile;
        this.revision++;
    }

    // ---- compact network form: health (0..255), condition and stuck projectiles, one byte each per part ----

    public byte[] encode() {
        byte[] data = new byte[BodyPart.count() * 3];
        for (int i = 0; i < BodyPart.count(); i++) {
            data[i * 3] = (byte) Math.round(this.health[i] * 255.0F);
            data[i * 3 + 1] = (byte) this.condition[i];
            data[i * 3 + 2] = this.stuck[i];
        }
        return data;
    }

    public void decode(byte[] data) {
        int parts = Math.min(BodyPart.count(), data.length / 3);
        for (int i = 0; i < parts; i++) {
            this.health[i] = (data[i * 3] & 0xFF) / 255.0F;
            this.condition[i] = Mth.clamp(data[i * 3 + 1], 0, PartCondition.values().length - 1);
            this.stuck[i] = (byte) Mth.clamp(data[i * 3 + 2], 0, MAX_STUCK_PER_PART);
        }
        this.revision++;
    }
}
