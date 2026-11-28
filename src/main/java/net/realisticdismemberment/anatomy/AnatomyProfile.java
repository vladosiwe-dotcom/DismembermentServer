package net.realisticdismemberment.anatomy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyPart;
import org.jetbrains.annotations.Nullable;

/**
 * Durability of every body part of one kind of creature. Part health is defined for a creature with
 * {@link #referenceHealth()} max health and scales with the actual creature (a stronger variant has tougher parts).
 * <p>
 * Profiles are built in for the supported creatures and can be added or replaced by data packs
 * ({@code data/<namespace>/realisticdismemberment/anatomy/<name>.json}), see {@link AnatomyProfiles}.
 */
public record AnatomyProfile(ResourceLocation id, float referenceHealth, Map<BodyPart, PartStats> parts, boolean headLossFatal) {

    public static final Codec<BodyPart> PART_CODEC = Codec.STRING.comapFlatMap(
            s -> {
                BodyPart part = BodyPart.byId(s);
                return part != null ? com.mojang.serialization.DataResult.success(part)
                        : com.mojang.serialization.DataResult.error(() -> "Unknown body part " + s);
            }, BodyPart::id);

    /** Data-pack form (the id comes from the file name). */
    public static final Codec<AnatomyProfile> BODY_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.floatRange(1.0F, 100000.0F).optionalFieldOf("reference_health", 20.0F).forGetter(AnatomyProfile::referenceHealth),
            Codec.unboundedMap(PART_CODEC, PartStats.CODEC).fieldOf("parts").forGetter(AnatomyProfile::parts),
            Codec.BOOL.optionalFieldOf("head_loss_fatal", true).forGetter(AnatomyProfile::headLossFatal)
    ).apply(i, (ref, parts, fatal) -> new AnatomyProfile(ResourceLocation.withDefaultNamespace("unnamed"), ref, parts, fatal)));

    public AnatomyProfile {
        parts = Map.copyOf(parts);
    }

    public AnatomyProfile withId(ResourceLocation newId) {
        return new AnatomyProfile(newId, this.referenceHealth, this.parts, this.headLossFatal);
    }

    @Nullable
    public PartStats stats(BodyPart part) {
        return this.parts.get(part);
    }

    /** Stats of a part, or a neutral fallback derived from the part's default share of health. */
    public PartStats statsOrDefault(BodyPart part) {
        PartStats stats = this.parts.get(part);
        return stats != null ? stats : PartStats.builder(this.referenceHealth * part.healthFraction()).build();
    }

    /** Max health of a part for this particular creature. */
    public float partMaxHealth(LivingEntity entity, BodyPart part, float configMultiplier) {
        float scale = Math.max(0.1F, entity.getMaxHealth() / this.referenceHealth);
        return Math.max(0.5F, this.statsOrDefault(part).maxHealth() * scale * configMultiplier);
    }

    public static Builder builder(ResourceLocation id, float referenceHealth) {
        return new Builder(id, referenceHealth);
    }

    public static final class Builder {
        private final ResourceLocation id;
        private final float referenceHealth;
        private final Map<BodyPart, PartStats> parts = new EnumMap<>(BodyPart.class);
        private boolean headLossFatal = true;

        private Builder(ResourceLocation id, float referenceHealth) {
            this.id = id;
            this.referenceHealth = referenceHealth;
        }

        public Builder part(BodyPart part, PartStats stats) {
            this.parts.put(part, stats);
            return this;
        }

        /** Same stats for a right part and its left mirror. */
        public Builder pair(BodyPart right, PartStats stats) {
            this.parts.put(right, stats);
            this.parts.put(right.opposite(), stats);
            return this;
        }

        public Builder headLossNotFatal() {
            this.headLossFatal = false;
            return this;
        }

        public AnatomyProfile build() {
            return new AnatomyProfile(this.id, this.referenceHealth, this.parts, this.headLossFatal);
        }
    }
}
