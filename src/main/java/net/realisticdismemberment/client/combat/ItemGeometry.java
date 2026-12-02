package net.realisticdismemberment.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where a held item's blade lies in the hand: grip, tip and axis in the arm's local space (right arm, model space,
 * blocks), computed from the item's real model — its third-person display transform as the item layer applies it
 * (vanilla's {@code item/handheld}, the mace's own transform, the trident's 3D in-hand model, resource packs and other
 * mods' models alike). The arm animation turns the arm so that this axis follows the blade's path.
 */
public record ItemGeometry(Vector3f grip, Vector3f tip, Vector3f axis, float wristAngle) {
    private static final Vector3f ARM_DOWN = new Vector3f(0.0F, 1.0F, 0.0F);
    private static final Map<Item, ItemGeometry> CACHE = new IdentityHashMap<>();
    /** The vanilla handheld sword, used when nothing better is known. */
    public static final ItemGeometry HANDHELD = compute(handheldTransform(), false);

    private static Matrix4f layerBase() {
        // ItemInHandLayer: arm.translateAndRotate, then X -90, Y 180, translate(1/16, 2/16, -10/16)
        return new Matrix4f().rotateX(-Mth.HALF_PI).rotateY(Mth.PI).translate(1.0F / 16.0F, 0.125F, -0.625F);
    }

    private static Matrix4f handheldTransform() {
        return layerBase().translate(0.0F, 4.0F / 16.0F, 0.5F / 16.0F)
                .rotate(new org.joml.Quaternionf().rotationXYZ(0.0F, -90.0F * Mth.DEG_TO_RAD, 55.0F * Mth.DEG_TO_RAD)).scale(0.85F);
    }

    /**
     * @param m        arm-local transform up to the item model's own space (after the display transform)
     * @param trident  the 3D trident model (drawn by its block-entity renderer along its Y axis) instead of a sprite
     */
    private static ItemGeometry compute(Matrix4f m, boolean trident) {
        Matrix4f item = new Matrix4f(m).translate(-0.5F, -0.5F, -0.5F);
        Vector3f a;
        Vector3f b;
        if (trident) {
            // TridentItem: rendered with scale(1, -1, -1); the shaft runs from the butt (model y 27 px) to the prongs (y -4 px)
            Matrix4f t = new Matrix4f(item).scale(1.0F, -1.0F, -1.0F);
            a = t.transformPosition(new Vector3f(0.0F, 27.0F / 16.0F, 0.0F));
            b = t.transformPosition(new Vector3f(0.0F, -4.0F / 16.0F, 0.0F));
        } else {
            // a flat sprite: handle in the lower left corner, point in the upper right one
            a = item.transformPosition(new Vector3f(1.5F / 16.0F, 1.5F / 16.0F, 0.5F));
            b = item.transformPosition(new Vector3f(15.0F / 16.0F, 15.0F / 16.0F, 0.5F));
        }
        Vector3f axis = new Vector3f(b).sub(a).normalize();
        // the grip: the point of the shaft nearest the fist (the end of the arm, about 10 pixels down)
        Vector3f fist = new Vector3f(-1.0F / 16.0F, 10.0F / 16.0F, 0.0F);
        float along = new Vector3f(fist).sub(a).dot(axis);
        float length = b.distance(a);
        Vector3f grip = new Vector3f(axis).mul(Mth.clamp(along, 0.0F, length * 0.9F)).add(a);
        float wrist = (float) Math.acos(Mth.clamp(axis.dot(ARM_DOWN), -1.0F, 1.0F));
        return new ItemGeometry(grip, b, axis, wrist);
    }

    /** The geometry of the item as held in the main hand (cached per item; cleared on resource reload). */
    public static ItemGeometry of(ItemStack stack) {
        if (stack.isEmpty()) {
            return HANDHELD;
        }
        return CACHE.computeIfAbsent(stack.getItem(), item -> {
            try {
                Minecraft mc = Minecraft.getInstance();
                BakedModel model = mc.getItemRenderer().getModel(stack, mc.level, null, 0);
                PoseStack ps = new PoseStack();
                ps.last().pose().set(layerBase());
                model.applyTransform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, ps, false);
                return compute(new Matrix4f(ps.last().pose()), item instanceof TridentItem);
            } catch (RuntimeException e) {
                return HANDHELD;
            }
        });
    }

    public static void clear() {
        CACHE.clear();
    }
}
