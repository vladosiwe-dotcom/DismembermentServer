package net.realisticdismemberment.anatomy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.util.Mth;
import net.realisticdismemberment.hit.AttackType;

/**
 * Durability of one body part in an {@link AnatomyProfile}.
 *
 * @param maxHealth             part health (in health points) for a creature with the profile's reference max health
 * @param resistance            fraction of incoming part damage that is ignored (0 = none, 0.9 = very tough)
 * @param vulnerability         per attack type multiplier of part damage (missing types count as 1)
 * @param criticalThreshold     health ratio at or below which the part is critically damaged (useless, can be cut off)
 * @param severable             whether the part can be cut off at all
 * @param severResistance       divides the chance that a blow cuts the part off (bone and sinew)
 * @param penetrationResistance kinetic energy (projectile speed in blocks per tick) a projectile loses passing through
 */
public record PartStats(float maxHealth, float resistance, Map<AttackType, Float> vulnerability, float criticalThreshold,
                        boolean severable, float severResistance, float penetrationResistance) {

    public static final Codec<PartStats> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.floatRange(0.5F, 10000.0F).fieldOf("max_health").forGetter(PartStats::maxHealth),
            Codec.floatRange(0.0F, 0.95F).optionalFieldOf("resistance", 0.0F).forGetter(PartStats::resistance),
            Codec.unboundedMap(AttackType.CODEC, Codec.floatRange(0.0F, 10.0F)).optionalFieldOf("vulnerability", Map.of()).forGetter(PartStats::vulnerability),
            Codec.floatRange(0.0F, 0.95F).optionalFieldOf("critical_threshold", 0.2F).forGetter(PartStats::criticalThreshold),
            Codec.BOOL.optionalFieldOf("severable", true).forGetter(PartStats::severable),
            Codec.floatRange(0.1F, 20.0F).optionalFieldOf("sever_resistance", 1.0F).forGetter(PartStats::severResistance),
            Codec.floatRange(0.0F, 20.0F).optionalFieldOf("penetration_resistance", 1.0F).forGetter(PartStats::penetrationResistance)
    ).apply(i, PartStats::new));

    public PartStats {
        vulnerability = Map.copyOf(vulnerability);
        resistance = Mth.clamp(resistance, 0.0F, 0.95F);
        criticalThreshold = Mth.clamp(criticalThreshold, 0.0F, 0.95F);
    }

    public float vulnerabilityTo(AttackType type) {
        return this.vulnerability.getOrDefault(type, 1.0F);
    }

    public static Builder builder(float maxHealth) {
        return new Builder(maxHealth);
    }

    public static final class Builder {
        private final float maxHealth;
        private float resistance;
        private final Map<AttackType, Float> vulnerability = new EnumMap<>(AttackType.class);
        private float criticalThreshold = 0.2F;
        private boolean severable = true;
        private float severResistance = 1.0F;
        private float penetrationResistance = 1.0F;

        private Builder(float maxHealth) {
            this.maxHealth = maxHealth;
        }

        public Builder resistance(float value) {
            this.resistance = value;
            return this;
        }

        public Builder vulnerable(AttackType type, float multiplier) {
            this.vulnerability.put(type, multiplier);
            return this;
        }

        public Builder critical(float threshold) {
            this.criticalThreshold = threshold;
            return this;
        }

        public Builder notSeverable() {
            this.severable = false;
            return this;
        }

        public Builder severResistance(float value) {
            this.severResistance = value;
            return this;
        }

        public Builder penetration(float value) {
            this.penetrationResistance = value;
            return this;
        }

        public PartStats build() {
            return new PartStats(this.maxHealth, this.resistance, this.vulnerability, this.criticalThreshold, this.severable,
                    this.severResistance, this.penetrationResistance);
        }
    }
}
