package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.detached.DetachedPartEntity;

/**
 * Draws a detached part from the source creature's own model cubes (sliced like on the living body), with flesh
 * at the cut, spinning and tumbling as simulated by {@link DetachedPartEntity}.
 */
public class DetachedPartRenderer extends EntityRenderer<DetachedPartEntity> {
    private record Piece(BodyPart bodyPart, ModelPart part, PartGeometry.Piece geometry, float from, float to, boolean children, boolean first) {
        ModelPart.Cube cube() {
            return geometry.cube();
        }

        /** Renders in the piece's own space: the geometry child's offset (model replacement mods) is applied. */
        void push(PoseStack poseStack) {
            poseStack.pushPose();
            geometry.transform(poseStack);
        }
    }

    public DetachedPartRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.15F;
    }

    @Override
    public ResourceLocation getTextureLocation(DetachedPartEntity entity) {
        SourceModels.Source source = SourceModels.resolve(entity);
        return source != null ? source.texture() : LivingBodyRenderer.FLESH;
    }

    @Override
    public void render(DetachedPartEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers, int light) {
        SourceModels.Source source = SourceModels.resolve(entity);
        if (source == null) {
            return;
        }
        ClientModelMappings.ResolvedModel resolved = ClientModelMappings.resolve(source.model());
        if (resolved == null || resolved.mapping() == null) {
            return;
        }
        List<Piece> pieces = new ArrayList<>();
        Set<BodyPart> segments = entity.segments();
        for (BodyPart part : segments) {
            for (ModelMapping.Segment segment : resolved.mapping().segments(part)) {
                if (!segment.detached()) {
                    continue;
                }
                ModelPart modelPart = resolved.part(segment.partName());
                if (modelPart == null || !modelPart.visible && !segment.withChildren()) {
                    continue;
                }
                // the body keeps a short stump where a whole limb was cut off; the piece starts below it so that body
                // and piece together have exactly the original length
                float from = part == entity.rootPart() && part.isUpperLimb() && segment.from() <= 0.0F && !segment.withChildren()
                        ? LimbRenderPlan.STUMP : segment.from();
                List<PartGeometry.Piece> geometry = PartGeometry.of(modelPart);
                for (int i = 0; i < geometry.size(); i++) {
                    if (segment.cube() < 0 || segment.cube() == i) {
                        pieces.add(new Piece(part, modelPart, geometry.get(i), from, segment.to(), segment.withChildren(), i == 0));
                    }
                }
            }
        }
        if (pieces.isEmpty()) {
            return;
        }

        // centre of the geometry, so the piece spins around its middle
        float[] box = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (Piece piece : pieces) {
            float[] b = CubeSlicer.bounds(piece.cube(), piece.from(), piece.to());
            ModelPart child = piece.geometry().child();
            if (child != null) {
                // geometry children are positioned by their pivot; their rotation is ignored for this rough centre
                b = new float[] {b[0] + child.x, b[1] + child.y, b[2] + child.z, b[3] + child.x, b[4] + child.y, b[5] + child.z};
            }
            for (int i = 0; i < 3; i++) {
                box[i] = Math.min(box[i], b[i]);
                box[i + 3] = Math.max(box[i + 3], b[i + 3]);
            }
        }
        float cx = (box[0] + box[3]) * 0.5F / 16.0F;
        float cy = (box[1] + box[4]) * 0.5F / 16.0F;
        float cz = (box[2] + box[5]) * 0.5F / 16.0F;
        float halfThickness = Math.min(box[3] - box[0], box[5] - box[2]) * 0.5F / 16.0F;

        float scale = entity.sourceScale();
        poseStack.pushPose();
        // fading pieces sink into the ground during their last seconds
        int remaining = entity.lifetime() - entity.age();
        if (remaining < DetachedPartEntity.FADE_TICKS) {
            poseStack.translate(0.0F, -(1.0F - (remaining - partialTick) / DetachedPartEntity.FADE_TICKS) * 0.3F, 0.0F);
        }
        poseStack.translate(0.0F, halfThickness * scale, 0.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - Mth.rotLerp(partialTick, entity.prevYaw, entity.yaw)));
        poseStack.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partialTick, entity.prevPitch, entity.pitch)));
        poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(partialTick, entity.prevRoll, entity.roll)));
        poseStack.scale(-scale, -scale, scale);
        poseStack.translate(-cx, -cy, -cz);

        int overlay = OverlayTexture.NO_OVERLAY;
        VertexConsumer skin = buffers.getBuffer(RenderType.entityCutoutNoCull(source.texture()));
        for (Piece piece : pieces) {
            piece.push(poseStack);
            CubeSlicer.render(poseStack.last(), skin, piece.cube(), piece.from(), piece.to(), light, overlay, -1);
            poseStack.popPose();
        }
        // children (hat, nose, ears) of whole parts, in their rest pose relative to the parent
        for (Piece piece : pieces) {
            if (piece.children() && piece.first()) {
                for (ModelPart child : piece.part().children.values()) {
                    if (PartGeometry.isGeometryChild(piece.part(), child)) {
                        // its cubes are drawn above; its own children (eyes, nose) still belong to the piece
                        poseStack.pushPose();
                        child.translateAndRotate(poseStack);
                        for (ModelPart grandchild : child.children.values()) {
                            PartPose stored = grandchild.storePose();
                            grandchild.resetPose();
                            grandchild.render(poseStack, skin, light, overlay);
                            grandchild.loadPose(stored);
                        }
                        poseStack.popPose();
                        continue;
                    }
                    PartPose stored = child.storePose();
                    child.resetPose();
                    child.render(poseStack, skin, light, overlay);
                    child.loadPose(stored);
                }
            }
        }

        VertexConsumer flesh = buffers.getBuffer(RenderType.entityCutoutNoCull(LivingBodyRenderer.FLESH));
        BodyPart root = entity.rootPart();
        for (Piece piece : pieces) {
            if (piece.children()) {
                // a head: the wound is at the neck
                if (piece.first() && (root == BodyPart.NECK || root == BodyPart.HEAD)) {
                    piece.push(poseStack);
                    CubeSlicer.cap(poseStack.last(), flesh, piece.cube(), CubeSlicer.yRange(piece.cube())[1], false, light, overlay, -1, 0.55F);
                    poseStack.popPose();
                }
                continue;
            }
            float[] range = CubeSlicer.yRange(piece.cube());
            piece.push(poseStack);
            // the cut where the piece was separated from the body
            if (piece.bodyPart() == root) {
                CubeSlicer.cap(poseStack.last(), flesh, piece.cube(), range[0] + (range[1] - range[0]) * piece.from(), true, light, overlay, -1, 1.0F);
            }
            // an earlier cut lower down (forearm already gone): close the open end of what is left
            if (piece.to() < 1.0F - 1.0E-3F && !hasLowerSlice(pieces, piece)) {
                CubeSlicer.cap(poseStack.last(), flesh, piece.cube(), range[0] + (range[1] - range[0]) * piece.to(), false, light, overlay, -1, 1.0F);
            }
            poseStack.popPose();
        }
        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffers, light);
    }

    private static boolean hasLowerSlice(List<Piece> pieces, Piece upper) {
        for (Piece other : pieces) {
            if (other != upper && other.cube() == upper.cube() && Math.abs(other.from() - upper.to()) < 1.0E-3F) {
                return true;
            }
        }
        return false;
    }
}
