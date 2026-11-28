package net.realisticdismemberment.bodypart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Spatial description of a creature's body: one {@link PartZone} per segment, expressed in model pixels for a
 * creature of {@link #modelHeight()} pixels. At runtime zones are scaled to the creature's real height.
 */
public final class BodyLayout {
    /** Standard biped (player, zombie, skeleton, piglin): legs 12px, torso 12px, head 8px. */
    public static final BodyLayout BIPED = builder(32.0F)
            .zone(BodyPart.HEAD, -4, 24, -4, 4, 32, 4)
            .zone(BodyPart.NECK, -3, 22.5F, -2.5F, 3, 25.5F, 2.5F)
            .zone(BodyPart.TORSO, -4, 12, -2, 4, 24, 2)
            .symmetric(BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, 4, 18, -2, 8, 24, 2)
            .symmetric(BodyPart.RIGHT_FOREARM, BodyPart.LEFT_FOREARM, 4, 11, -2, 8, 18, 2)
            .symmetric(BodyPart.RIGHT_THIGH, BodyPart.LEFT_THIGH, 0, 6, -2, 4, 12, 2)
            .symmetric(BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG, 0, 0, -2, 4, 6, 2)
            .build();

    /**
     * Zombies (zombie, husk, drowned, zombie villager): biped whose arms are held straight forward at shoulder height,
     * exactly like the vanilla zombie model poses them.
     */
    public static final BodyLayout BIPED_ARMS_FORWARD = builder(32.0F)
            .zone(BodyPart.HEAD, -4, 24, -4, 4, 32, 4)
            .zone(BodyPart.NECK, -3, 22.5F, -2.5F, 3, 25.5F, 2.5F)
            .zone(BodyPart.TORSO, -4, 12, -2, 4, 24, 2)
            .symmetric(BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, 4, 20, -2, 8, 24, 4)
            .symmetric(BodyPart.RIGHT_FOREARM, BodyPart.LEFT_FOREARM, 4, 20, 4, 8, 24, 10)
            .symmetric(BodyPart.RIGHT_THIGH, BodyPart.LEFT_THIGH, 0, 6, -2, 4, 12, 2)
            .symmetric(BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG, 0, 0, -2, 4, 6, 2)
            .swing(1.4F, 0.0F)
            .build();

    /** Villager-type body (villagers, illagers, witches): taller 10px head, deeper torso, arms held in front. */
    public static final BodyLayout VILLAGER = builder(34.0F)
            .zone(BodyPart.HEAD, -4, 24, -4, 4, 34, 4)
            .zone(BodyPart.NECK, -3, 22.5F, -3, 3, 25.5F, 3)
            .zone(BodyPart.TORSO, -4, 12, -3, 4, 24, 3)
            .symmetric(BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, 4, 17, -3, 8, 23, 3)
            .symmetric(BodyPart.RIGHT_FOREARM, BodyPart.LEFT_FOREARM, 3, 14, 1, 8, 19, 7)
            .symmetric(BodyPart.RIGHT_THIGH, BodyPart.LEFT_THIGH, 0, 6, -2, 4, 12, 2)
            .symmetric(BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG, 0, 0, -2, 4, 6, 2)
            .swing(0.7F, 0.0F)
            .build();

    private final float modelHeight;
    private final float legSwing;
    private final float armSwing;
    private final Map<BodyPart, PartZone> zones;
    private final List<PartZone> zoneList;

    private BodyLayout(float modelHeight, float legSwing, float armSwing, Map<BodyPart, PartZone> zones) {
        this.modelHeight = modelHeight;
        this.legSwing = legSwing;
        this.armSwing = armSwing;
        this.zones = Collections.unmodifiableMap(new EnumMap<>(zones));
        this.zoneList = List.copyOf(zones.values());
    }

    public float modelHeight() {
        return this.modelHeight;
    }

    /** Amplitude (radians at full walking speed) of the leg swing of the vanilla model, 0 when legs do not swing. */
    public float legSwing() {
        return this.legSwing;
    }

    /** Amplitude of the arm swing while walking, 0 for arms held in a fixed pose. */
    public float armSwing() {
        return this.armSwing;
    }

    @Nullable
    public PartZone zone(BodyPart part) {
        return this.zones.get(part);
    }

    public List<PartZone> zones() {
        return this.zoneList;
    }

    public boolean has(BodyPart part) {
        return this.zones.containsKey(part);
    }

    public static Builder builder(float modelHeight) {
        return new Builder(modelHeight);
    }

    public static final class Builder {
        private final float modelHeight;
        private float legSwing;
        private float armSwing;
        private final Map<BodyPart, PartZone> zones = new EnumMap<>(BodyPart.class);

        /** Walking animation of the vanilla model the zones follow. */
        public Builder swing(float legs, float arms) {
            this.legSwing = legs;
            this.armSwing = arms;
            return this;
        }

        private Builder(float modelHeight) {
            this.modelHeight = modelHeight;
        }

        public Builder zone(BodyPart part, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
            this.zones.put(part, new PartZone(part, minX, minY, minZ, maxX, maxY, maxZ));
            return this;
        }

        /** Defines the right-hand zone and its mirror on the left side. */
        public Builder symmetric(BodyPart right, BodyPart left, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
            PartZone zone = new PartZone(right, minX, minY, minZ, maxX, maxY, maxZ);
            this.zones.put(right, zone);
            this.zones.put(left, zone.mirrored(left));
            return this;
        }

        public Builder remove(BodyPart part) {
            this.zones.remove(part);
            return this;
        }

        public BodyLayout build() {
            if (!this.zones.containsKey(BodyPart.TORSO)) {
                throw new IllegalStateException("A body layout needs at least a torso zone");
            }
            return new BodyLayout(this.modelHeight, this.legSwing, this.armSwing, new ArrayList<>(this.zones.values()).stream()
                    .collect(java.util.stream.Collectors.toMap(PartZone::part, z -> z, (a, b) -> a, () -> new EnumMap<>(BodyPart.class))));
        }
    }
}
