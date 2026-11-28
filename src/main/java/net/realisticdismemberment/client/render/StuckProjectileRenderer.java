package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import org.joml.Vector3f;

/**
 * Draws arrows stuck in a creature exactly in the body parts they hit (vanilla only draws stuck arrows on players,
 * at random places). Positions are stable per creature, part and arrow index, on the surface of the part's cube,
 * shafts pointing out.
 */
public final class StuckProjectileRenderer {
    private static final ResourceLocation ARROW = ResourceLocation.withDefaultNamespace("textures/entity/projectiles/arrow.png");

    private StuckProjectileRenderer() {}

    public static void render(LivingEntity entity, EntityModel<?> model, BodyState state, ClientModelMappings.ResolvedModel resolved,
                              LimbRenderPlan plan, PoseStack poseStack, MultiBufferSource buffers, int light, int overlay) {
        if (state.totalStuck() == 0 || resolved.mapping() == null) {
            return;
        }
        VertexConsumer consumer = null;
        for (BodyPart part : BodyPart.values()) {
            int count = state.stuck(part);
            if (count == 0 || state.isMissing(part)) {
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
            ModelPart modelPart = chain.get(chain.size() - 1);
            List<PartGeometry.Piece> geometry = resolved.geometry(segment.partName()).stream().filter(java.util.Objects::nonNull).toList();
            if (geometry.isEmpty() || (plan != null && plan.entries.containsKey(segment.partName()) && !plan.entries.get(segment.partName()).originallyVisible)) {
                continue;
            }
            if (consumer == null) {
                consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(ARROW));
            }
            PartGeometry.Piece piece = geometry.get(Math.max(0, segment.cube()) % geometry.size());
            ModelPart.Cube cube = piece.cube();
            poseStack.pushPose();
            LivingBodyRenderer.applyAge(poseStack, model, part == BodyPart.HEAD);
            chain.forEach(p -> p.translateAndRotate(poseStack));
            piece.transform(poseStack);
            for (int k = 0; k < count; k++) {
                RandomSource random = RandomSource.create(entity.getId() * 9973L + part.ordinal() * 131L + k);
                drawArrow(poseStack.last(), consumer, cube, segment.from(), segment.to(), random, light, overlay);
            }
            poseStack.popPose();
        }
    }

    /** One arrow: entry point on a side face of the slice, shaft sticking out, slightly tilted. */
    private static void drawArrow(PoseStack.Pose pose, VertexConsumer consumer, ModelPart.Cube cube, float from, float to,
                                  RandomSource random, int light, int overlay) {
        float[] b = CubeSlicer.bounds(cube, from, to);
        float x = Mth.lerp(random.nextFloat(), b[0], b[3]);
        float y = Mth.lerp(0.15F + random.nextFloat() * 0.7F, b[1], b[4]);
        float z = Mth.lerp(random.nextFloat(), b[2], b[5]);
        // snap to one of the four side faces, the shaft points out of it
        Vector3f out = new Vector3f();
        switch (random.nextInt(4)) {
            case 0 -> { x = b[0]; out.set(-1, 0, 0); }
            case 1 -> { x = b[3]; out.set(1, 0, 0); }
            case 2 -> { z = b[2]; out.set(0, 0, -1); }
            default -> { z = b[5]; out.set(0, 0, 1); }
        }
        out.add((random.nextFloat() - 0.5F) * 0.6F, (random.nextFloat() - 0.5F) * 0.6F, (random.nextFloat() - 0.5F) * 0.6F).normalize();
        drawShaft(pose, consumer, new Vector3f(x, y, z), out, light, overlay);
    }

    /** An arrow entering at {@code point} (model pixels) with its shaft sticking out along {@code out}. */
    public static void drawShaft(PoseStack.Pose pose, VertexConsumer consumer, Vector3f point, Vector3f out, int light, int overlay) {
        Vector3f side1 = new Vector3f(out).cross(Math.abs(out.y) < 0.9F ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0)).normalize();
        Vector3f side2 = new Vector3f(out).cross(side1).normalize();
        float inside = 1.5F;
        float outside = 7.0F;
        float half = 1.25F;
        Vector3f start = new Vector3f(point).sub(new Vector3f(out).mul(inside));
        Vector3f end = new Vector3f(point).add(new Vector3f(out).mul(outside));
        // two crossed planes, as vanilla draws arrow shafts (texture: shaft at u 0..0.5, v 0..5/32)
        quad(pose, consumer, start, end, side1, half, light, overlay);
        quad(pose, consumer, start, end, side2, half, light, overlay);
    }

    public static RenderType renderType() {
        return RenderType.entityCutoutNoCull(ARROW);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer consumer, Vector3f start, Vector3f end, Vector3f side, float half,
                             int light, int overlay) {
        Vector3f[] corners = {
                new Vector3f(start).sub(new Vector3f(side).mul(half)), new Vector3f(end).sub(new Vector3f(side).mul(half)),
                new Vector3f(end).add(new Vector3f(side).mul(half)), new Vector3f(start).add(new Vector3f(side).mul(half))};
        float[][] uv = {{0.0F, 0.0F}, {0.5F, 0.0F}, {0.5F, 5.0F / 32.0F}, {0.0F, 5.0F / 32.0F}};
        Vector3f normal = pose.transformNormal(new Vector3f(side).cross(new Vector3f(end).sub(start)).normalize(), new Vector3f());
        Vector3f p = new Vector3f();
        for (int i = 0; i < 4; i++) {
            pose.pose().transformPosition(corners[i].x() / 16.0F, corners[i].y() / 16.0F, corners[i].z() / 16.0F, p);
            consumer.addVertex(p.x(), p.y(), p.z(), -1, uv[i][0], uv[i][1], overlay, light, normal.x(), normal.y(), normal.z());
        }
    }
}
