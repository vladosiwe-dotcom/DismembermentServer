package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Renders a vertical slice of a vanilla {@link ModelPart.Cube} using the cube's own polygons and UVs.
 * <p>
 * Limb cubes hang along +Y in part space (shoulder/hip at the minimum Y). Cutting the side faces at a fraction of
 * that height and interpolating their UVs reproduces exactly the pixels of the original texture, so the upper arm
 * left on a body or a forearm lying on the ground look identical to the intact limb. Cut planes are closed with a
 * flesh-textured cap.
 */
public final class CubeSlicer {
    private static final float EPS = 1.0E-3F;

    private CubeSlicer() {}

    /** Y extent of the cube's real (inflated) geometry. */
    public static float[] yRange(ModelPart.Cube cube) {
        float lo = Float.POSITIVE_INFINITY;
        float hi = Float.NEGATIVE_INFINITY;
        for (ModelPart.Polygon polygon : cube.polygons) {
            for (ModelPart.Vertex vertex : polygon.vertices) {
                lo = Math.min(lo, vertex.pos.y());
                hi = Math.max(hi, vertex.pos.y());
            }
        }
        return new float[]{lo, hi};
    }

    /** Model-space bounds of the slice {minX, minY, minZ, maxX, maxY, maxZ} in pixels. */
    public static float[] bounds(ModelPart.Cube cube, float from, float to) {
        float[] y = yRange(cube);
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;
        for (ModelPart.Polygon polygon : cube.polygons) {
            for (ModelPart.Vertex vertex : polygon.vertices) {
                minX = Math.min(minX, vertex.pos.x());
                maxX = Math.max(maxX, vertex.pos.x());
                minZ = Math.min(minZ, vertex.pos.z());
                maxZ = Math.max(maxZ, vertex.pos.z());
            }
        }
        return new float[]{minX, lerp(y[0], y[1], from), minZ, maxX, lerp(y[0], y[1], to), maxZ};
    }

    /**
     * Draws the part of {@code cube} between {@code from} and {@code to} (fractions of its height).
     * Cut planes are not closed here; draw them afterwards with {@link #caps} into a separate buffer (render types
     * must not be interleaved within one buffer source).
     */
    public static void render(PoseStack.Pose pose, VertexConsumer consumer, ModelPart.Cube cube, float from, float to,
                              int light, int overlay, int color) {
        if (to - from <= EPS) {
            return;
        }
        Matrix4f matrix = pose.pose();
        float[] range = yRange(cube);
        float yLo = range[0];
        float yHi = range[1];
        float cutLo = lerp(yLo, yHi, from);
        float cutHi = lerp(yLo, yHi, to);
        Vector3f normal = new Vector3f();
        Vector3f pos = new Vector3f();

        for (ModelPart.Polygon polygon : cube.polygons) {
            ModelPart.Vertex[] vertices = polygon.vertices;
            boolean horizontal = isHorizontal(vertices);
            if (horizontal) {
                float y = vertices[0].pos.y();
                boolean top = Math.abs(y - yLo) < EPS;
                if ((top && from > EPS) || (!top && to < 1.0F - EPS)) {
                    continue; // this end face was cut away
                }
            }
            pose.transformNormal(polygon.normal, normal);
            for (ModelPart.Vertex vertex : vertices) {
                float x = vertex.pos.x();
                float y = vertex.pos.y();
                float z = vertex.pos.z();
                float u = vertex.u;
                float v = vertex.v;
                if (!horizontal) {
                    ModelPart.Vertex partner = partner(vertices, vertex);
                    if (partner != null) {
                        boolean atLow = Math.abs(y - yLo) < EPS;
                        ModelPart.Vertex low = atLow ? vertex : partner;
                        ModelPart.Vertex high = atLow ? partner : vertex;
                        float t = atLow ? from : to;
                        y = atLow ? cutLo : cutHi;
                        u = lerp(low.u, high.u, t);
                        v = lerp(low.v, high.v, t);
                    }
                }
                matrix.transformPosition(x / 16.0F, y / 16.0F, z / 16.0F, pos);
                consumer.addVertex(pos.x(), pos.y(), pos.z(), color, u, v, overlay, light, normal.x(), normal.y(), normal.z());
            }
        }
    }

    /** Closes the cut planes of the slice [from, to] with flesh quads. */
    public static void caps(PoseStack.Pose pose, VertexConsumer consumer, ModelPart.Cube cube, float from, float to,
                            int light, int overlay, int color) {
        if (to - from <= EPS) {
            return;
        }
        float[] range = yRange(cube);
        if (from > EPS) {
            cap(pose, consumer, cube, lerp(range[0], range[1], from), true, light, overlay, color, 1.0F);
        }
        if (to < 1.0F - EPS) {
            cap(pose, consumer, cube, lerp(range[0], range[1], to), false, light, overlay, color, 1.0F);
        }
    }

    /**
     * A flat flesh quad across the cube at height {@code y}.
     * @param facingUp true when the visible side faces towards the cube's minimum Y
     * @param inset    1 for the full cross-section, smaller for a narrower wound (e.g. a neck)
     */
    public static void cap(PoseStack.Pose pose, VertexConsumer consumer, ModelPart.Cube cube, float y, boolean facingUp,
                           int light, int overlay, int color, float inset) {
        float[] b = bounds(cube, 0.0F, 1.0F);
        float cx = (b[0] + b[3]) * 0.5F;
        float cz = (b[2] + b[5]) * 0.5F;
        float hx = (b[3] - b[0]) * 0.5F * inset;
        float hz = (b[5] - b[2]) * 0.5F * inset;
        Matrix4f matrix = pose.pose();
        Matrix3f normalMatrix = pose.normal();
        Vector3f normal = normalMatrix.transform(new Vector3f(0.0F, facingUp ? -1.0F : 1.0F, 0.0F));
        float[][] corners = {{cx - hx, cz - hz, 0, 0}, {cx + hx, cz - hz, 1, 0}, {cx + hx, cz + hz, 1, 1}, {cx - hx, cz + hz, 0, 1}};
        Vector3f pos = new Vector3f();
        for (int i = 0; i < 4; i++) {
            float[] c = corners[facingUp ? i : 3 - i];
            matrix.transformPosition(c[0] / 16.0F, y / 16.0F, c[1] / 16.0F, pos);
            consumer.addVertex(pos.x(), pos.y(), pos.z(), color, c[2], c[3], overlay, light, normal.x(), normal.y(), normal.z());
        }
    }

    private static boolean isHorizontal(ModelPart.Vertex[] vertices) {
        float y = vertices[0].pos.y();
        for (ModelPart.Vertex vertex : vertices) {
            if (Math.abs(vertex.pos.y() - y) > EPS) {
                return false;
            }
        }
        return true;
    }

    /** The vertex of the same face that sits directly above/below (same x and z). */
    @Nullable
    private static ModelPart.Vertex partner(ModelPart.Vertex[] vertices, ModelPart.Vertex vertex) {
        for (ModelPart.Vertex other : vertices) {
            if (other != vertex && Math.abs(other.pos.x() - vertex.pos.x()) < EPS && Math.abs(other.pos.z() - vertex.pos.z()) < EPS
                    && Math.abs(other.pos.y() - vertex.pos.y()) > EPS) {
                return other;
            }
        }
        return null;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
