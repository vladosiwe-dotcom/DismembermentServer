package net.realisticdismemberment.integration.epicfight;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitContextProvider;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;
import net.realisticdismemberment.hit.WeaponClassifier;
import org.jetbrains.annotations.Nullable;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.collider.Collider;
import yesman.epicfight.api.collider.MultiCollider;
import yesman.epicfight.api.collider.OBBCollider;
import yesman.epicfight.api.model.Armature;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.item.CapabilityItem;
import yesman.epicfight.world.capabilities.item.WeaponCategory;
import yesman.epicfight.world.damagesource.EpicFightDamageSource;
import yesman.epicfight.world.damagesource.StunType;

/**
 * Locates hits delivered by Epic Fight attack animations.
 * <p>
 * The weapon is modelled as a segment through its collider (the longest axis of the collider box, in the space of
 * the joint the collider is bound to). The attacker's armature is posed at several moments between the previous and
 * the current animation time, which sweeps that segment through space exactly as the weapon moved during the tick in
 * which Epic Fight registered the hit. Every point of the blade is followed along its own path; the first point
 * that enters one of the target's body zones gives the contact point, the struck part and the real direction of
 * motion at contact. Attacker height and position are part of this geometry automatically.
 * <p>
 * The attack type starts from the weapon category and is refined physically: an edged weapon moving along its own
 * axis is a thrust (pierce), a pointed weapon swung sideways hits with its edge or shaft.
 */
public final class EpicFightHitProvider implements HitContextProvider {
    private static final int TIME_SAMPLES = 6;
    private static final int BLADE_SAMPLES = 5;

    @Nullable
    private static final Field COLLIDER_CENTER = field(Collider.class, "modelCenter");
    @Nullable
    private static final Field OBB_VERTICES = field(OBBCollider.class, "modelVertices");
    @Nullable
    private static final Field MULTI_COLLIDERS = field(MultiCollider.class, "colliders");

    /** Weapon geometry in joint space: blade base, blade tip. */
    private record Blade(Vec3 base, Vec3 tip) {
        Vec3 at(float f) {
            return this.base.add(this.tip.subtract(this.base).scale(f));
        }
    }

    @Override
    public String name() {
        return "epicfight";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    @Nullable
    public HitInfo resolve(LivingEntity target, DamageSource source, float amount, CreatureAdapter adapter, BodyState state, BodyFrame frame) {
        if (!(source instanceof EpicFightDamageSource efSource) || !DismembermentConfig.EPICFIGHT_INTEGRATION.get()) {
            return null;
        }
        if (!(source.getEntity() instanceof LivingEntity attacker) || source.getDirectEntity() != attacker) {
            return null; // projectiles fired by Epic Fight entities are located by the vanilla provider
        }
        LivingEntityPatch<?> patch = EpicFightCapabilities.getEntityPatch(attacker, LivingEntityPatch.class);
        StaticAnimation animation = efSource.getAnimation().get();
        if (patch == null || !(animation instanceof AttackAnimation attack)) {
            return null;
        }
        AnimationPlayer player = patch.getAnimator().getPlayerFor(efSource.getAnimation());
        if (player == null || player.getRealAnimation() == null || player.getRealAnimation().get() != attack) {
            return null;
        }
        float time = player.getElapsedTime();
        float prevTime = Math.min(player.getPrevElapsedTime(), time);
        AttackAnimation.Phase phase = attack.getPhaseByTime(time);
        AttackAnimation.JointColliderPair[] colliders = phase.getColliders();
        if (colliders == null || colliders.length == 0) {
            return null;
        }
        Armature armature = patch.getArmature();
        Joint joint = colliders[0].getFirst();
        Collider collider = colliders[0].getSecond() != null ? colliders[0].getSecond() : patch.getColliderMatching(phase.getHand());
        // Epic Fight fills the used item for players; for mobs it may be empty, then the item in the attacking hand counts
        ItemStack weapon = efSource.getUsedItem();
        if (weapon.isEmpty()) {
            weapon = attacker.getItemInHand(phase.effectiveHand(patch));
        }
        AttackType baseType = classify(weapon);
        float force = Math.max(1.0F + amount / 10.0F, efSource.calculateImpact() * stunFactor(efSource.getStunType()));

        if (joint == null || armature == null || joint.equals(armature.rootJoint)) {
            // whole-body attacks (charges, shield bashes, kicks bound to the root): the body is the weapon,
            // it strikes at the attacker's own centre height
            Vec3 from = attacker.getBoundingBox().getCenter();
            Vec3 dir = target.getBoundingBox().getCenter().subtract(from);
            dir = new Vec3(dir.x, 0.0, dir.z).normalize();
            BodyPart part = frame.locate(from, dir, from.add(dir), state.severedParts());
            // a weapon still cuts or stabs during such moves; only an empty-handed body slam is blunt
            AttackType type = weapon.isEmpty() ? AttackType.BLUNT : baseType;
            return new HitInfo(part, frame.entryPoint(part, from, dir), dir, type, force, weapon, attacker, this.name(), HitShape.POINT);
        }

        Blade blade = blade(collider);
        // world positions of every blade point at every sampled moment of this tick's part of the animation
        Vec3[][] points = new Vec3[TIME_SAMPLES + 1][BLADE_SAMPLES];
        for (int k = 0; k <= TIME_SAMPLES; k++) {
            float t = prevTime + (time - prevTime) * k / TIME_SAMPLES;
            OpenMatrix4f transform = jointToWorld(patch, attack, armature, joint, t);
            for (int p = 0; p < BLADE_SAMPLES; p++) {
                points[k][p] = toWorld(transform, blade.at(p / (float) (BLADE_SAMPLES - 1)));
            }
        }

        var missing = state.severedParts();
        BodyPart part = null;
        Vec3 contact = null;
        Vec3 motion = null;
        int contactBladeIndex = -1;
        float earliest = Float.POSITIVE_INFINITY;
        for (int k = 1; k <= TIME_SAMPLES && part == null; k++) {
            for (int p = 0; p < BLADE_SAMPLES; p++) {
                Vec3 a = points[k - 1][p];
                Vec3 b = points[k][p];
                BodyFrame.SegmentHit hit = frame.segment(a, b, missing);
                if (hit != null && hit.fraction() < earliest) {
                    earliest = hit.fraction();
                    part = hit.part();
                    contact = a.add(b.subtract(a).scale(hit.fraction()));
                    motion = b.subtract(a);
                    contactBladeIndex = p;
                }
            }
        }
        if (part == null) {
            // Epic Fight's collider (a box, larger than our zones) touched the creature, but no blade point entered a
            // zone during this tick (grazing hit or the hit was registered on contact before the sweep): take the blade
            // point nearest to the body at the current moment and the zone closest to it
            Vec3 center = target.getBoundingBox().getCenter();
            Vec3 nearest = points[TIME_SAMPLES][0];
            contactBladeIndex = 0;
            for (int p = 1; p < BLADE_SAMPLES; p++) {
                if (points[TIME_SAMPLES][p].distanceToSqr(center) < nearest.distanceToSqr(center)) {
                    nearest = points[TIME_SAMPLES][p];
                    contactBladeIndex = p;
                }
            }
            part = frame.nearest(nearest, missing);
            contact = nearest;
            motion = points[TIME_SAMPLES][contactBladeIndex].subtract(points[0][contactBladeIndex]);
        }
        if (motion.lengthSqr() < 1.0E-6) {
            motion = target.getBoundingBox().getCenter().subtract(attacker.getEyePosition());
        }
        Vec3 dir = motion.normalize();
        Vec3 axis = points[TIME_SAMPLES][BLADE_SAMPLES - 1].subtract(points[TIME_SAMPLES][0]);
        AttackType type = refine(baseType, dir, axis, contactBladeIndex);
        if (Boolean.getBoolean("realisticdismemberment.debugHits")) {
            RealisticDismemberment.LOGGER.info("EF hit: weapon={} category={} base={} final={} bladeIndex={} along={}", weapon,
                    EpicFightCapabilities.getItemStackCapability(weapon).getWeaponCategory(), baseType, type, contactBladeIndex,
                    axis.lengthSqr() > 1.0E-6 ? Math.abs(dir.dot(axis.normalize())) : -1);
        }
        return new HitInfo(part, contact, dir, type, force, weapon, attacker, this.name(), HitShape.POINT);
    }

    /**
     * Thrusts and swings. The blade axis runs from base to tip; motion along it is a stab, motion across it a cut.
     */
    static AttackType refine(AttackType base, Vec3 motion, Vec3 axis, int bladeIndex) {
        if (axis.lengthSqr() < 1.0E-6 || base == AttackType.BLUNT) {
            return base;
        }
        double along = Math.abs(motion.normalize().dot(axis.normalize()));
        boolean tip = bladeIndex >= BLADE_SAMPLES - 2;
        if (base == AttackType.SLASH && along > 0.75) {
            return AttackType.PIERCE; // thrust with an edged weapon
        }
        if (base == AttackType.PIERCE && along < 0.35) {
            return tip ? AttackType.SLASH : AttackType.BLUNT; // spear swung sideways: the point cuts, the shaft bludgeons
        }
        return base;
    }

    /** Pose-space to world transform of a joint at an animation time (same maths as Epic Fight's colliders). */
    private static OpenMatrix4f jointToWorld(LivingEntityPatch<?> patch, AttackAnimation attack, Armature armature, Joint joint, float time) {
        Pose pose = attack.getPoseByTime(patch, time, 1.0F);
        OpenMatrix4f transform = armature.getBoundTransformFor(pose, joint);
        LivingEntity entity = patch.getOriginal();
        OpenMatrix4f toWorld = OpenMatrix4f.createTranslation(-(float) entity.getX(), (float) entity.getY(), -(float) entity.getZ());
        transform.mulFront(toWorld.mulBack(patch.getModelMatrix(1.0F)));
        return transform;
    }

    /** Epic Fight model space mirrors X and Z relative to world space. */
    private static Vec3 toWorld(OpenMatrix4f transform, Vec3 local) {
        Vec3 c = OpenMatrix4f.transform(transform, local);
        return new Vec3(-c.x, c.y, -c.z);
    }

    /**
     * Blade segment of a collider in joint space: through the box centre along its longest half-extent. Falls back
     * to the centre point (or the joint) when the shape cannot be read.
     */
    static Blade blade(@Nullable Collider collider) {
        Collider shape = collider;
        if (shape instanceof MultiCollider<?> && MULTI_COLLIDERS != null) {
            try {
                Object list = MULTI_COLLIDERS.get(shape);
                if (list instanceof List<?> children && !children.isEmpty() && children.get(0) instanceof Collider first) {
                    shape = first;
                }
            } catch (IllegalAccessException ignored) {
                // keep the multi collider itself
            }
        }
        Vec3 center = read(COLLIDER_CENTER, shape, Vec3.class);
        if (center == null) {
            center = Vec3.ZERO;
        }
        if (shape instanceof OBBCollider) {
            Vec3[] vertices = read(OBB_VERTICES, shape, Vec3[].class);
            if (vertices != null && vertices.length > 1 && vertices[1] != null) {
                Vec3 half = new Vec3(Math.abs(vertices[1].x), Math.abs(vertices[1].y), Math.abs(vertices[1].z));
                Vec3 axis;
                if (half.z >= half.x && half.z >= half.y) {
                    axis = new Vec3(0, 0, half.z);
                } else if (half.y >= half.x) {
                    axis = new Vec3(0, half.y, 0);
                } else {
                    axis = new Vec3(half.x, 0, 0);
                }
                // the base is the end nearer to the joint (the hand), the tip the far end
                Vec3 a = center.subtract(axis);
                Vec3 b = center.add(axis);
                return a.lengthSqr() <= b.lengthSqr() ? new Blade(a, b) : new Blade(b, a);
            }
        }
        return new Blade(center, center);
    }

    @Nullable
    private static <T> T read(@Nullable Field field, @Nullable Object owner, Class<T> type) {
        if (field == null || owner == null) {
            return null;
        }
        try {
            Object value = field.get(owner);
            return type.isInstance(value) ? type.cast(value) : null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    @Nullable
    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            RealisticDismemberment.LOGGER.warn("Epic Fight field {}.{} not accessible; weapon shape falls back to a point", owner.getSimpleName(), name, e);
            return null;
        }
    }

    static AttackType classify(ItemStack weapon) {
        if (weapon.is(WeaponClassifier.SLASHING) || weapon.is(WeaponClassifier.PIERCING) || weapon.is(WeaponClassifier.BLUNT)) {
            return WeaponClassifier.classify(weapon);
        }
        WeaponCategory category = EpicFightCapabilities.getItemStackCapability(weapon).getWeaponCategory();
        if (category instanceof CapabilityItem.WeaponCategories known) {
            return switch (known) {
                case SWORD, LONGSWORD, TACHI, UCHIGATANA, GREATSWORD, AXE, DAGGER, HOE -> AttackType.SLASH;
                case SPEAR, TRIDENT, RANGED -> AttackType.PIERCE;
                case PICKAXE, SHOVEL, SHIELD -> AttackType.BLUNT;
                // Epic Fight uses the fist moveset for items it does not treat as weapons; what lands is still the item
                case FIST, NOT_WEAPON -> WeaponClassifier.classify(weapon);
            };
        }
        return WeaponClassifier.classify(weapon);
    }

    private static float stunFactor(StunType stun) {
        return switch (stun) {
            case KNOCKDOWN -> 1.6F;
            case NEUTRALIZE -> 1.5F;
            case LONG -> 1.3F;
            case FALL -> 1.2F;
            case NONE -> 0.8F;
            default -> 1.0F;
        };
    }
}
