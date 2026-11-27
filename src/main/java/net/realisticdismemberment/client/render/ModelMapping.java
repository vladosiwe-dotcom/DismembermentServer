package net.realisticdismemberment.client.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.realisticdismemberment.bodypart.BodyPart;

/**
 * Client-side description of which pieces of a vanilla model make up each {@link BodyPart}.
 * A segment is a named model part, optionally one cube of it, and a vertical slice of that cube.
 */
public final class ModelMapping {
    /**
     * @param partName model part name ({@code right_arm}, {@code arms}, ...)
     * @param cube     cube index inside the part, or -1 for all cubes
     * @param from     start of the slice (0 = top of the cube)
     * @param to       end of the slice (1 = bottom of the cube)
     * @param withChildren draw the part's child parts too (heads: hat, nose)
     * @param detached     part of the geometry drawn for a cut-off piece (false for alternative poses such as
     *                     crossed villager arms, which would overlap the primary geometry)
     */
    public record Segment(String partName, int cube, float from, float to, boolean withChildren, boolean detached) {}

    private final Map<BodyPart, List<Segment>> segments;

    private ModelMapping(Map<BodyPart, List<Segment>> segments) {
        this.segments = segments;
    }

    public List<Segment> segments(BodyPart part) {
        return this.segments.getOrDefault(part, List.of());
    }

    public Map<BodyPart, List<Segment>> all() {
        return this.segments;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Map<BodyPart, List<Segment>> segments = new EnumMap<>(BodyPart.class);

        public Builder add(BodyPart part, String partName, int cube, float from, float to, boolean detached) {
            this.segments.computeIfAbsent(part, p -> new ArrayList<>()).add(new Segment(partName, cube, from, to, false, detached));
            return this;
        }

        public Builder add(BodyPart part, String partName, int cube, float from, float to) {
            return this.add(part, partName, cube, from, to, true);
        }

        public Builder whole(BodyPart part, String partName) {
            this.segments.computeIfAbsent(part, p -> new ArrayList<>()).add(new Segment(partName, -1, 0.0F, 1.0F, true, true));
            return this;
        }

        /** Upper segment = top half of the cube, lower segment = bottom half. */
        public Builder limb(BodyPart upper, BodyPart lower, String partName, int cube) {
            this.add(upper, partName, cube, 0.0F, 0.5F);
            this.add(lower, partName, cube, 0.5F, 1.0F);
            return this;
        }

        /** Like {@link #limb} but only used on the living model (an alternative pose of the same limb). */
        public Builder poseOnlyLimb(BodyPart upper, BodyPart lower, String partName, int cube) {
            this.add(upper, partName, cube, 0.0F, 0.5F, false);
            this.add(lower, partName, cube, 0.5F, 1.0F, false);
            return this;
        }

        public ModelMapping build() {
            Map<BodyPart, List<Segment>> copy = new EnumMap<>(BodyPart.class);
            this.segments.forEach((k, v) -> copy.put(k, List.copyOf(v)));
            return new ModelMapping(Collections.unmodifiableMap(copy));
        }
    }

    /** {@link net.minecraft.client.model.HumanoidModel} and subclasses (players, zombies, skeletons, piglins). */
    public static final ModelMapping BIPED = builder()
            .whole(BodyPart.HEAD, "head").whole(BodyPart.HEAD, "hat")
            .whole(BodyPart.TORSO, "body").whole(BodyPart.TORSO, "jacket")
            .limb(BodyPart.RIGHT_ARM, BodyPart.RIGHT_FOREARM, "right_arm", -1)
            .limb(BodyPart.RIGHT_ARM, BodyPart.RIGHT_FOREARM, "right_sleeve", -1)
            .limb(BodyPart.LEFT_ARM, BodyPart.LEFT_FOREARM, "left_arm", -1)
            .limb(BodyPart.LEFT_ARM, BodyPart.LEFT_FOREARM, "left_sleeve", -1)
            .limb(BodyPart.RIGHT_THIGH, BodyPart.RIGHT_LEG, "right_leg", -1)
            .limb(BodyPart.RIGHT_THIGH, BodyPart.RIGHT_LEG, "right_pants", -1)
            .limb(BodyPart.LEFT_THIGH, BodyPart.LEFT_LEG, "left_leg", -1)
            .limb(BodyPart.LEFT_THIGH, BodyPart.LEFT_LEG, "left_pants", -1)
            .build();

    /** {@link net.minecraft.client.model.IllagerModel}: crossed arms plus separate attack arms. */
    public static final ModelMapping ILLAGER = builder()
            .whole(BodyPart.HEAD, "head")
            .add(BodyPart.TORSO, "body", -1, 0.0F, 1.0F, false)
            .limb(BodyPart.RIGHT_ARM, BodyPart.RIGHT_FOREARM, "right_arm", -1)
            .limb(BodyPart.LEFT_ARM, BodyPart.LEFT_FOREARM, "left_arm", -1)
            .poseOnlyLimb(BodyPart.RIGHT_ARM, BodyPart.RIGHT_FOREARM, "arms", 0)
            .poseOnlyLimb(BodyPart.LEFT_ARM, BodyPart.LEFT_FOREARM, "left_shoulder", 0)
            .add(BodyPart.RIGHT_FOREARM, "arms", 1, 0.0F, 1.0F, false)
            .add(BodyPart.LEFT_FOREARM, "arms", 1, 0.0F, 1.0F, false)
            .limb(BodyPart.RIGHT_THIGH, BodyPart.RIGHT_LEG, "right_leg", -1)
            .limb(BodyPart.LEFT_THIGH, BodyPart.LEFT_LEG, "left_leg", -1)
            .build();

    /** {@link net.minecraft.client.model.VillagerModel} (villagers, wandering traders, witches). */
    public static final ModelMapping VILLAGER = builder()
            .whole(BodyPart.HEAD, "head")
            .add(BodyPart.TORSO, "body", -1, 0.0F, 1.0F, false)
            .limb(BodyPart.RIGHT_ARM, BodyPart.RIGHT_FOREARM, "arms", 0)
            .limb(BodyPart.LEFT_ARM, BodyPart.LEFT_FOREARM, "arms", 1)
            .add(BodyPart.RIGHT_FOREARM, "arms", 2, 0.0F, 1.0F, false)
            .add(BodyPart.LEFT_FOREARM, "arms", 2, 0.0F, 1.0F, false)
            .limb(BodyPart.RIGHT_THIGH, BodyPart.RIGHT_LEG, "right_leg", -1)
            .limb(BodyPart.LEFT_THIGH, BodyPart.LEFT_LEG, "left_leg", -1)
            .build();
}
