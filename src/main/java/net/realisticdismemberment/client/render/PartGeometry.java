package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.model.geom.ModelPart;

/**
 * The cubes that make up a model part. Normally they are the part's own cubes. Model replacement mods (Entity Model
 * Features, used by Fresh Animations) can leave the vanilla part empty and put its boxes into custom child parts,
 * possibly nested; those children are then the part's geometry, sliced and hidden together with it instead of being
 * drawn as attachments.
 */
public final class PartGeometry {
    /** One cube in the space of the last part of {@code path} (empty path: the part itself). */
    public record Piece(List<ModelPart> path, ModelPart.Cube cube) {
        public void transform(PoseStack poseStack) {
            for (ModelPart part : path) {
                part.translateAndRotate(poseStack);
            }
        }

        /** Rough centre in the owning part's space: offsets of the path's pivots, rotations ignored. */
        float[] centre() {
            float x = (cube.minX + cube.maxX) * 0.5F;
            float y = (cube.minY + cube.maxY) * 0.5F;
            float z = (cube.minZ + cube.maxZ) * 0.5F;
            for (ModelPart part : path) {
                x += part.x;
                y += part.y;
                z += part.z;
            }
            return new float[] {x, y, z};
        }
    }

    private static Predicate<ModelPart> customGeometry = part -> false;

    private PartGeometry() {}

    public static void setCustomGeometry(Predicate<ModelPart> predicate) {
        customGeometry = predicate;
    }

    /** The part's cubes, or the cubes of its custom geometry children in tree order. */
    public static List<Piece> of(ModelPart part) {
        List<Piece> pieces = new ArrayList<>();
        if (!part.cubes.isEmpty()) {
            part.cubes.forEach(cube -> pieces.add(new Piece(List.of(), cube)));
            return pieces;
        }
        collect(part, new ArrayList<>(), pieces);
        return pieces;
    }

    private static void collect(ModelPart parent, List<ModelPart> path, List<Piece> out) {
        for (ModelPart child : parent.children.values()) {
            if (!customGeometry.test(child)) {
                continue;
            }
            List<ModelPart> childPath = new ArrayList<>(path);
            childPath.add(child);
            List<ModelPart> frozen = List.copyOf(childPath);
            child.cubes.forEach(cube -> out.add(new Piece(frozen, cube)));
            collect(child, childPath, out);
        }
    }

    /**
     * The part's geometry ordered like {@code reference} (the vanilla part's cubes), so that mapping cube indices keep
     * their meaning: each reference cube takes the unused piece of the same size whose centre is closest on the
     * creature's left-right axis. A reference cube without a counterpart gets no piece (it is then never drawn).
     */
    public static List<Piece> matched(ModelPart part, List<ModelPart.Cube> reference) {
        List<Piece> available = of(part);
        if (!part.cubes.isEmpty() || reference.isEmpty() || available.isEmpty()) {
            return available;
        }
        List<Piece> ordered = new ArrayList<>(reference.size());
        boolean[] used = new boolean[available.size()];
        for (ModelPart.Cube ref : reference) {
            float refX = (ref.minX + ref.maxX) * 0.5F;
            int best = -1;
            float bestCost = Float.MAX_VALUE;
            for (int i = 0; i < available.size(); i++) {
                if (used[i]) {
                    continue;
                }
                ModelPart.Cube c = available.get(i).cube();
                float sizeError = Math.abs((c.maxX - c.minX) - (ref.maxX - ref.minX)) + Math.abs((c.maxY - c.minY) - (ref.maxY - ref.minY))
                        + Math.abs((c.maxZ - c.minZ) - (ref.maxZ - ref.minZ));
                if (sizeError > 1.5F) {
                    continue;
                }
                float cost = sizeError * 10.0F + Math.abs(available.get(i).centre()[0] - refX);
                if (cost < bestCost) {
                    bestCost = cost;
                    best = i;
                }
            }
            if (best >= 0) {
                used[best] = true;
                ordered.add(available.get(best));
            } else {
                ordered.add(null);
            }
        }
        return ordered;
    }

    /** True when {@code child} holds {@code parent}'s geometry rather than being an attachment of its own. */
    public static boolean isGeometryChild(ModelPart parent, ModelPart child) {
        return parent.cubes.isEmpty() && customGeometry.test(child);
    }
}
