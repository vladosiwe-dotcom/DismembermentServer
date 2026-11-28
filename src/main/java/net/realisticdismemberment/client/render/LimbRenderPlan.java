package net.realisticdismemberment.client.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import org.jetbrains.annotations.Nullable;

/**
 * What has to change on one creature's model this frame: parts to hide, the slices of them that must still be
 * drawn (upper arm left after losing a forearm, a short stump at the shoulder), and wound overlays.
 */
public final class LimbRenderPlan {
    /** Length (fraction of the limb cube) of the stump left when a limb is cut at the shoulder or hip. */
    public static final float STUMP = 0.12F;

    /** A model part that is hidden on the vanilla render and redrawn partially by the layer. */
    public static final class Entry {
        public final String name;
        public final ModelPart part;
        public final List<ModelPart> chain;
        /** Visible [from, to] ranges for each cube index. */
        public final List<List<float[]>> visible;
        public boolean originallyVisible;
        /** The whole part including its child parts (hat, nose, ears) was cut off. */
        public boolean childrenRemoved;
        /** The part's own visibility flag before it was hidden, restored after rendering. */
        public boolean ownVisible;

        Entry(String name, ModelPart part, List<ModelPart> chain, List<List<float[]>> visible) {
            this.name = name;
            this.part = part;
            this.chain = chain;
            this.visible = visible;
        }
    }

    public record Overlay(String partName, int cube, float from, float to, float alpha, boolean head) {}

    public final ClientModelMappings.ResolvedModel model;
    public final Map<String, Entry> entries = new LinkedHashMap<>();
    public final List<Overlay> overlays = new ArrayList<>();
    /** Decapitated: draw the neck wound on top of the torso. */
    public boolean neckWound;

    private LimbRenderPlan(ClientModelMappings.ResolvedModel model) {
        this.model = model;
    }

    @Nullable
    public static LimbRenderPlan build(ClientModelMappings.ResolvedModel model, BodyState state, boolean hideSevered, boolean overlays) {
        return build(model, state, hideSevered, overlays, false);
    }

    /** @param headSeparating the neck is cut but the head is still on its way off: keep drawing it */
    public static LimbRenderPlan build(ClientModelMappings.ResolvedModel model, BodyState state, boolean hideSevered, boolean overlays,
                                       boolean headSeparating) {
        ModelMapping mapping = model.mapping();
        if (mapping == null) {
            return null;
        }
        LimbRenderPlan plan = new LimbRenderPlan(model);
        if (hideSevered) {
            Map<String, Map<Integer, List<float[]>>> removed = new HashMap<>();
            java.util.Set<String> removedWithChildren = new java.util.HashSet<>();
            for (BodyPart part : BodyPart.values()) {
                if (!state.isSevered(part) || (headSeparating && (part == BodyPart.HEAD || part == BodyPart.NECK))) {
                    continue;
                }
                boolean cutHere = part.parent() == null || !state.isSevered(part.parent());
                for (ModelMapping.Segment segment : mapping.segments(part)) {
                    // a limb cut at the shoulder/hip leaves a short stump
                    float from = cutHere && segment.from() <= 0.0F && !segment.withChildren() ? STUMP : segment.from();
                    if (segment.withChildren()) {
                        removedWithChildren.add(segment.partName());
                    }
                    removed.computeIfAbsent(segment.partName(), k -> new HashMap<>())
                            .computeIfAbsent(segment.cube(), k -> new ArrayList<>())
                            .add(new float[]{from, segment.to()});
                }
            }
            plan.neckWound = state.isSevered(BodyPart.NECK) && !headSeparating;
            for (Map.Entry<String, Map<Integer, List<float[]>>> e : removed.entrySet()) {
                ModelPart part = model.part(e.getKey());
                if (part == null) {
                    continue;
                }
                int cubes = model.geometry(e.getKey()).size();
                List<List<float[]>> visible = new ArrayList<>(cubes);
                List<float[]> all = e.getValue().getOrDefault(-1, List.of());
                for (int i = 0; i < cubes; i++) {
                    List<float[]> cut = new ArrayList<>(all);
                    cut.addAll(e.getValue().getOrDefault(i, List.of()));
                    visible.add(complement(cut));
                }
                Entry entry = new Entry(e.getKey(), part, model.chain(e.getKey()), visible);
                entry.childrenRemoved = removedWithChildren.contains(e.getKey());
                plan.entries.put(e.getKey(), entry);
            }
        }
        if (overlays) {
            for (BodyPart part : BodyPart.values()) {
                if (state.isMissing(part)) {
                    continue;
                }
                PartCondition condition = state.condition(part);
                float alpha = switch (condition) {
                    case BRUISED -> 0.35F;
                    case WOUNDED -> 0.65F;
                    case BROKEN -> 0.9F;
                    default -> 0.0F;
                };
                if (alpha <= 0.0F) {
                    continue;
                }
                for (ModelMapping.Segment segment : mapping.segments(part)) {
                    plan.overlays.add(new Overlay(segment.partName(), segment.cube(), segment.from(), segment.to(), alpha, part == BodyPart.HEAD));
                }
            }
        }
        return plan.entries.isEmpty() && plan.overlays.isEmpty() && !plan.neckWound ? null : plan;
    }

    /** [0,1] minus the union of the given ranges. */
    private static List<float[]> complement(List<float[]> cut) {
        cut.sort((a, b) -> Float.compare(a[0], b[0]));
        List<float[]> result = new ArrayList<>();
        float cursor = 0.0F;
        for (float[] range : cut) {
            if (range[0] > cursor + 1.0E-3F) {
                result.add(new float[]{cursor, range[0]});
            }
            cursor = Math.max(cursor, range[1]);
        }
        if (cursor < 1.0F - 1.0E-3F) {
            result.add(new float[]{cursor, 1.0F});
        }
        return result;
    }

    /** Visible parts of [from, to] on a cube, taking hidden entries into account. */
    public List<float[]> visibleWithin(String partName, int cube, float from, float to) {
        Entry entry = this.entries.get(partName);
        if (entry == null) {
            return List.of(new float[]{from, to});
        }
        if (!entry.originallyVisible) {
            return List.of();
        }
        List<float[]> result = new ArrayList<>();
        for (float[] r : entry.visible.get(cube)) {
            float a = Math.max(r[0], from);
            float b = Math.min(r[1], to);
            if (b - a > 1.0E-3F) {
                result.add(new float[]{a, b});
            }
        }
        return result;
    }
}
