package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.model.geom.ModelPart;
import org.jetbrains.annotations.Nullable;

/**
 * The cubes that make up a model part. Normally they are the part's own cubes. Model replacement mods (Entity Model
 * Features, used by Fresh Animations) can leave the vanilla part empty and put its boxes into custom child parts;
 * those children are then the part's geometry, sliced and hidden together with it instead of drawn as children.
 */
public final class PartGeometry {
    /** One cube, in the part's space or, when {@code child} is set, in that child's space. */
    public record Piece(@Nullable ModelPart child, ModelPart.Cube cube) {
        public void transform(PoseStack poseStack) {
            if (child != null) {
                child.translateAndRotate(poseStack);
            }
        }
    }

    private static Predicate<ModelPart> customGeometry = part -> false;

    private PartGeometry() {}

    public static void setCustomGeometry(Predicate<ModelPart> predicate) {
        customGeometry = predicate;
    }

    public static List<Piece> of(ModelPart part) {
        List<Piece> pieces = new ArrayList<>();
        if (!part.cubes.isEmpty()) {
            part.cubes.forEach(cube -> pieces.add(new Piece(null, cube)));
            return pieces;
        }
        for (ModelPart child : part.children.values()) {
            if (isGeometryChild(part, child)) {
                child.cubes.forEach(cube -> pieces.add(new Piece(child, cube)));
            }
        }
        return pieces;
    }

    /** True when {@code child} holds {@code parent}'s geometry rather than being an attachment of its own. */
    public static boolean isGeometryChild(ModelPart parent, ModelPart child) {
        return parent.cubes.isEmpty() && !child.cubes.isEmpty() && customGeometry.test(child);
    }
}
