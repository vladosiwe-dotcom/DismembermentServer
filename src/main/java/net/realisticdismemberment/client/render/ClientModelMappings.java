package net.realisticdismemberment.client.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.IllagerModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.jetbrains.annotations.Nullable;

/**
 * Chooses a {@link ModelMapping} for a model instance and resolves its part names to the model's
 * {@link ModelPart}s (with their parent chain). Results are cached per model instance.
 * Other mods register mappings for their model classes through {@link #register}.
 */
public final class ClientModelMappings {
    private record Entry(Predicate<EntityModel<?>> matcher, ModelMapping mapping) {}

    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();
    private static final Map<EntityModel<?>, ResolvedModel> CACHE = new WeakHashMap<>();
    private static final ResolvedModel NONE = new ResolvedModel(null, Map.of());

    static {
        // most specific first
        register(m -> m instanceof IllagerModel<?>, ModelMapping.ILLAGER);
        register(m -> m instanceof VillagerModel<?>, ModelMapping.VILLAGER);
        register(m -> m instanceof HumanoidModel<?>, ModelMapping.BIPED);
    }

    private ClientModelMappings() {}

    public static void register(Predicate<EntityModel<?>> matcher, ModelMapping mapping) {
        ENTRIES.add(new Entry(matcher, mapping));
    }

    /** Resolved mapping for this model, or {@code null} if the model is not understood. */
    @Nullable
    public static ResolvedModel resolve(EntityModel<?> model) {
        ResolvedModel resolved = CACHE.get(model);
        if (resolved == null) {
            resolved = build(model);
            CACHE.put(model, resolved);
        }
        return resolved == NONE ? null : resolved;
    }

    private static ResolvedModel build(EntityModel<?> model) {
        for (Entry entry : ENTRIES) {
            if (entry.matcher().test(model)) {
                Map<String, List<ModelPart>> chains = new java.util.HashMap<>();
                for (List<ModelMapping.Segment> segments : entry.mapping().all().values()) {
                    for (ModelMapping.Segment segment : segments) {
                        if (!chains.containsKey(segment.partName())) {
                            List<ModelPart> chain = chain(model, segment.partName());
                            if (chain != null) {
                                chains.put(segment.partName(), chain);
                            }
                        }
                    }
                }
                return chains.isEmpty() ? NONE : new ResolvedModel(entry.mapping(), chains);
            }
        }
        return NONE;
    }

    /** Parts from the outermost ancestor to the named part (inclusive), or null when absent. */
    @Nullable
    private static List<ModelPart> chain(EntityModel<?> model, String name) {
        if (model instanceof HierarchicalModel<?> hierarchical) {
            List<ModelPart> path = new ArrayList<>();
            return find(hierarchical.root(), name, path) ? path : null;
        }
        if (model instanceof HumanoidModel<?> humanoid) {
            ModelPart part = switch (name) {
                case "head" -> humanoid.head;
                case "hat" -> humanoid.hat;
                case "body" -> humanoid.body;
                case "right_arm" -> humanoid.rightArm;
                case "left_arm" -> humanoid.leftArm;
                case "right_leg" -> humanoid.rightLeg;
                case "left_leg" -> humanoid.leftLeg;
                default -> model instanceof PlayerModel<?> player ? switch (name) {
                    case "right_sleeve" -> player.rightSleeve;
                    case "left_sleeve" -> player.leftSleeve;
                    case "right_pants" -> player.rightPants;
                    case "left_pants" -> player.leftPants;
                    case "jacket" -> player.jacket;
                    default -> null;
                } : null;
            };
            return part == null ? null : List.of(part);
        }
        return null;
    }

    private static boolean find(ModelPart current, String name, List<ModelPart> path) {
        path.add(current);
        for (Map.Entry<String, ModelPart> child : current.children.entrySet()) {
            if (child.getKey().equals(name)) {
                path.add(child.getValue());
                return true;
            }
            if (find(child.getValue(), name, path)) {
                return true;
            }
        }
        path.remove(path.size() - 1);
        return false;
    }

    /** A model with its mapping resolved to concrete parts. */
    public record ResolvedModel(@Nullable ModelMapping mapping, Map<String, List<ModelPart>> chains) {
        @Nullable
        public ModelPart part(String name) {
            List<ModelPart> chain = this.chains.get(name);
            return chain == null ? null : chain.get(chain.size() - 1);
        }

        @Nullable
        public List<ModelPart> chain(String name) {
            return this.chains.get(name);
        }
    }
}
