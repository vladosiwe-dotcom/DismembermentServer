package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import org.joml.Vector3f;

/**
 * Draws the recorded wound of each part ({@link BodyState#wound}) on the real geometry: a cut line oriented like the
 * blade's movement, or a puncture, on the face of the part's cube that was turned to the attacker, at the height of
 * the blow, in the creature's tissue (the same texture as its cut caps).
 */
public final class WoundMarkRenderer {
    private WoundMarkRenderer() {}

    public static void render(LivingEntity entity, EntityModel<?> model, BodyState state, ClientModelMappings.ResolvedModel resolved,
                              LimbRenderPlan plan, PoseStack poseStack, MultiBufferSource buffers, int light, int overlay) {
        if (resolved.mapping() == null) {
            return;
        }
        VertexConsumer consumer = null;
        for (BodyPart part : BodyPart.values()) {
            int[] wound = state.wound(part);
            if (wound[0] == 0 || state.isMissing(part)) {
                continue;
            }
            ModelMapping.Segment segment = null;
            for (ModelMapping.Segment candidate : resolved.mapping().segments(part)) {
                if (candidate.detached() && resolved.part(candidate.partName()) != null) {
                    segment = candidate;
                    break;
                }
            }
            if (segment == null) {
                continue;
            }
            List<ModelPart> chain = resolved.chain(segment.partName());
            if (plan != null && plan.entries.containsKey(segment.partName()) && !plan.entries.get(segment.partName()).originallyVisible) {
                continue;
            }
            List<PartGeometry.Piece> geometry = resolved.geometry(segment.partName()).stream().filter(java.util.Objects::nonNull).toList();
            if (geometry.isEmpty()) {
                continue;
            }
            PartGeometry.Piece piece = geometry.get(Math.max(0, segment.cube()) % geometry.size());
            if (consumer == null) {
                consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TissueTextures.cap(TissueTextures.of(entity))));
            }
            poseStack.pushPose();
            LivingBodyRenderer.applyAge(poseStack, model, part == BodyPart.HEAD);
            chain.forEach(p -> p.translateAndRotate(poseStack));
            piece.transform(poseStack);
            draw(poseStack.last(), consumer, CubeSlicer.bounds(piece.cube(), segment.from(), segment.to()), wound, light, overlay);
            poseStack.popPose();
        }
    }

    /** @param b slice bounds {minX, minY, minZ, maxX, maxY, maxZ} in model pixels (y down, -z the creature's front, -x its right) */
    private static void draw(PoseStack.Pose pose, VertexConsumer consumer, float[] b, int[] wound, int light, int overlay) {
        int kind = wound[0];
        int face = wound[1];
        float y = Mth.lerp(wound[2] / 255.0F, b[1], b[4]);
        y = Mth.clamp(y, b[1] + 0.8F, b[4] - 0.8F);
        Vector3f centre;
        Vector3f normal;
        Vector3f across;
        float width;
        float eps = 0.03F;
        switch (face) {
            case 0 -> { centre = new Vector3f((b[0] + b[3]) / 2, y, b[2] - eps); normal = new Vector3f(0, 0, -1); across = new Vector3f(-1, 0, 0); width = b[3] - b[0]; }
            case 1 -> { centre = new Vector3f((b[0] + b[3]) / 2, y, b[5] + eps); normal = new Vector3f(0, 0, 1); across = new Vector3f(-1, 0, 0); width = b[3] - b[0]; }
            case 2 -> { centre = new Vector3f(b[0] - eps, y, (b[2] + b[5]) / 2); normal = new Vector3f(-1, 0, 0); across = new Vector3f(0, 0, -1); width = b[5] - b[2]; }
            default -> { centre = new Vector3f(b[3] + eps, y, (b[2] + b[5]) / 2); normal = new Vector3f(1, 0, 0); across = new Vector3f(0, 0, -1); width = b[5] - b[2]; }
        }
        Vector3f up = new Vector3f(0, -1, 0); // model y points down
        Vector3f along;
        Vector3f side;
        float halfLength;
        float halfThickness;
        if (kind == BodyState.WOUND_PUNCTURE) {
            along = new Vector3f(across);
            side = new Vector3f(up);
            halfLength = 0.8F;
            halfThickness = 0.8F;
        } else {
            float angle = (kind - 1) * 22.5F * Mth.DEG_TO_RAD;
            along = new Vector3f(across).mul(Mth.cos(angle)).add(new Vector3f(up).mul(Mth.sin(angle))).normalize();
            side = new Vector3f(normal).cross(along).normalize();
            halfLength = Math.max(1.0F, width * 0.42F);
            halfThickness = 0.35F;
        }
        Vector3f[] corners = {
                new Vector3f(centre).sub(new Vector3f(along).mul(halfLength)).sub(new Vector3f(side).mul(halfThickness)),
                new Vector3f(centre).add(new Vector3f(along).mul(halfLength)).sub(new Vector3f(side).mul(halfThickness)),
                new Vector3f(centre).add(new Vector3f(along).mul(halfLength)).add(new Vector3f(side).mul(halfThickness)),
                new Vector3f(centre).sub(new Vector3f(along).mul(halfLength)).add(new Vector3f(side).mul(halfThickness))};
        // the middle of the cap texture: raw flesh (and bone dot for punctures)
        float[][] uv = {{0.30F, 0.45F}, {0.70F, 0.45F}, {0.70F, 0.55F}, {0.30F, 0.55F}};
        Vector3f n = pose.transformNormal(new Vector3f(normal), new Vector3f());
        Vector3f p = new Vector3f();
        for (int i = 0; i < 4; i++) {
            pose.pose().transformPosition(corners[i].x() / 16.0F, corners[i].y() / 16.0F, corners[i].z() / 16.0F, p);
            consumer.addVertex(p.x(), p.y(), p.z(), 0xFF7A1010, uv[i][0], uv[i][1], overlay, light, n.x(), n.y(), n.z());
        }
    }
}
