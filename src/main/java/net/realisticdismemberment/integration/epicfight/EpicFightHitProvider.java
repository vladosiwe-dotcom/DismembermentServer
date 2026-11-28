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

    /** Weapon geometry in joint space: blade base, blade tip, and the box's two shorter half extents. */
    private record Blade(Vec3 base, Vec3 tip, Vec3 side1, Vec3 side2) {
        Blade(Vec3 base, Vec3 tip) {
            this(base, tip, Vec3.ZERO, Vec3.ZERO);
        }

        Vec3 at(float f) {
            return this.base.add(this.tip.subtract(this.base).scale(f));
        }

        /**
         * Points filling the collider box: {@link #BLADE_SAMPLES} along the long axis times a 3x3 cross-section, so the
         * sweep covers the volume Epic Fight tests, not only its axis. Index = along * 9 + section.
         */
        Vec3[] volume() {
            Vec3[] points = new Vec3[BLADE_SAMPLES * 9];
            for (int a = 0; a < BLADE_SAMPLES; a++) {
                Vec3 p = this.at(a / (float) (BLADE_SAMPLES - 1));
                int i = 0;
                for (int u = -1; u <= 1; u++) {
                    for (int v = -1; v <= 1; v++) {
                        points[a * 9 + i++] = p.add(this.side1.scale(u)).add(this.side2.scale(v));
                    }
                }
            }
            return points;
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

    /** Every melee hit delivered by Epic Fight is Epic Fight's: never located by another provider. */
    @Override
    public boolean claims(DamageSource source) {
        return source instanceof EpicFightDamageSource && DismembermentConfig.EPICFIGHT_INTEGRATION.get()
                && source.getEntity() instanceof LivingEntity && source.getDirectEntity() == source.getEntity();
    }

    /** What the last located hit was based on (for logs and tests). */
    public record Decision(@Nullable BodyPart desired, BodyPart actual, java.util.Set<BodyPart> crossed, boolean nearestFallback,
                           String animation, int colliderPairs) {}

    @Nullable
    private static volatile Decision lastDecision;

    @Nullable
    public static Decision lastDecision() {
        return lastDecision;
    }

    /**
     * actualHitZone from the parts the real collider crossed (in time order): the aimed part (desiredTargetZone) when it
     * is among them, otherwise the first one crossed. Null when nothing was crossed: the aim alone never makes a hit.
     */
    @Nullable
    public static BodyPart choose(java.util.List<BodyPart> crossedInOrder, @Nullable BodyPart desired) {
        if (crossedInOrder.isEmpty()) {
            return null;
        }
        return desired != null && crossedInOrder.contains(desired) ? desired : crossedInOrder.get(0);
    }

    /** Same attacker, target, animation, phase and tick: one Epic Fight contact, processed once. */
    private static final java.util.Map<String, Long> SEEN = new java.util.HashMap<>();

    private static boolean duplicate(LivingEntity attacker, LivingEntity target, String animation, int phase) {
        long now = target.level().getGameTime();
        SEEN.values().removeIf(t -> now - t > 40);
        String key = attacker.getId() + "/" + target.getId() + "/" + animation + "/" + phase + "/" + now;
        return SEEN.put(key, now) != null;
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
        int phaseOrder = attack.getPhaseOrderByTime(time);
        String animationName = String.valueOf(efSource.getAnimation().registryName());
        if (duplicate(attacker, target, animationName, phaseOrder)) {
            return null; // claimed: the repeated report of one contact causes no second injury
        }
        AttackAnimation.JointColliderPair[] colliders = phase.getColliders();
        if (colliders == null || colliders.length == 0) {
            return null;
        }
        Armature armature = patch.getArmature();
        // Epic Fight fills the used item for players; for mobs it may be empty, then the item in the attacking hand counts
        ItemStack weapon = efSource.getUsedItem();
        if (weapon.isEmpty()) {
            weapon = attacker.getItemInHand(phase.effectiveHand(patch));
        }
        AttackType baseType = classify(weapon);
        float force = Math.max(1.0F + amount / 10.0F, efSource.calculateImpact() * stunFactor(efSource.getStunType()));
        var missing = state.severedParts();
        BodyPart desired = net.realisticdismemberment.combat.aim.AimRegistry.desired(attacker, target);

        Joint firstJoint = colliders[0].getFirst();
        if (firstJoint == null || armature == null || firstJoint.equals(armature.rootJoint)) {
            // whole-body attacks (charges, shield bashes, kicks bound to the root): the body is the weapon,
            // it strikes at the attacker's own centre height
            Vec3 from = attacker.getBoundingBox().getCenter();
            Vec3 dir = target.getBoundingBox().getCenter().subtract(from);
            dir = new Vec3(dir.x, 0.0, dir.z).normalize();
            BodyPart part = frame.locate(from, dir, from.add(dir), missing);
            // a weapon still cuts or stabs during such moves; only an empty-handed body slam is blunt
            AttackType type = weapon.isEmpty() ? AttackType.BLUNT : baseType;
            lastDecision = new Decision(desired, part, java.util.Set.of(part), false, animationName, colliders.length);
            return new HitInfo(part, frame.entryPoint(part, from, dir), dir, type, force, weapon, attacker, this.name(), HitShape.POINT);
        }

        // sweep every joint/collider pair of the phase through this tick's part of the animation, collecting every
        // anatomical zone a blade point enters (ordered by time)
        record Contact(BodyPart part, float order, Vec3 point, Vec3 motion, int bladeIndex, Vec3 axis) {}
        java.util.List<Contact> contacts = new java.util.ArrayList<>();
        Vec3 nearestPoint = null;
        Vec3 nearestMotion = null;
        Vec3 nearestAxis = Vec3.ZERO;
        int nearestIndex = 0;
        Vec3 center = target.getBoundingBox().getCenter();
        for (AttackAnimation.JointColliderPair pair : colliders) {
            Joint joint = pair.getFirst();
            if (joint == null || joint.equals(armature.rootJoint)) {
                continue;
            }
            Collider collider = pair.getSecond() != null ? pair.getSecond() : patch.getColliderMatching(phase.getHand());
            Blade blade = blade(collider);
            Vec3[] local = blade.volume();
            Vec3[][] points = new Vec3[TIME_SAMPLES + 1][local.length];
            for (int k = 0; k <= TIME_SAMPLES; k++) {
                float t = prevTime + (time - prevTime) * k / TIME_SAMPLES;
                OpenMatrix4f transform = jointToWorld(patch, attack, armature, joint, t);
                for (int p = 0; p < local.length; p++) {
                    points[k][p] = toWorld(transform, local[p]);
                }
            }
            // axis through the box centre: along index 0 and the last, cross-section centre (index 4)
            Vec3 axis = points[TIME_SAMPLES][(BLADE_SAMPLES - 1) * 9 + 4].subtract(points[TIME_SAMPLES][4]);
            for (int k = 1; k <= TIME_SAMPLES; k++) {
                for (int p = 0; p < local.length; p++) {
                    Vec3 a = points[k - 1][p];
                    Vec3 b = points[k][p];
                    for (BodyFrame.SegmentHit hit : frame.segmentAll(a, b, missing)) {
                        contacts.add(new Contact(hit.part(), k - 1 + hit.fraction(), a.add(b.subtract(a).scale(hit.fraction())), b.subtract(a), p / 9, axis));
                    }
                }
            }
            // the collider box at the last moment (inside a zone without having crossed into it during the interval)
            for (int p = 0; p < local.length; p++) {
                Vec3 q = points[TIME_SAMPLES][p];
                BodyFrame.SegmentHit inside = frame.segment(q, q, missing);
                if (inside != null) {
                    contacts.add(new Contact(inside.part(), TIME_SAMPLES, q, q.subtract(points[TIME_SAMPLES - 1][p]), p / 9, axis));
                }
                if (nearestPoint == null || q.distanceToSqr(center) < nearestPoint.distanceToSqr(center)) {
                    nearestPoint = q;
                    nearestMotion = q.subtract(points[0][p]);
                    nearestAxis = axis;
                    nearestIndex = p / 9;
                }
            }
        }
        if (nearestPoint == null) {
            return null; // no usable collider: unlocated (claimed, so no crosshair guess)
        }
        contacts.sort(java.util.Comparator.comparingDouble(Contact::order));
        java.util.Set<BodyPart> crossed = new java.util.LinkedHashSet<>();
        contacts.forEach(c -> crossed.add(c.part()));
        Contact chosen = null;
        BodyPart choice = choose(contacts.stream().map(Contact::part).toList(), desired);
        for (Contact c : contacts) {
            if (c.part() == choice) {
                chosen = c;
                break;
            }
        }
        BodyPart part;
        Vec3 contact;
        Vec3 motion;
        Vec3 axis;
        int contactBladeIndex;
        boolean nearestFallback = chosen == null;
        if (chosen != null) {
            part = chosen.part();
            contact = chosen.point();
            motion = chosen.motion();
            axis = chosen.axis();
            contactBladeIndex = chosen.bladeIndex();
        } else {
            // Epic Fight's collider box (larger than the zones) touched the creature but no blade point of the posed
            // collider entered a zone in this tick: the zone nearest to the collider point closest to the body.
            // Documented approximation, logged as such; never a missing part and never the crosshair.
            part = frame.nearest(nearestPoint, missing);
            contact = nearestPoint;
            motion = nearestMotion;
            axis = nearestAxis;
            contactBladeIndex = nearestIndex;
        }
        if (motion.lengthSqr() < 1.0E-6) {
            motion = target.getBoundingBox().getCenter().subtract(attacker.getEyePosition());
        }
        Vec3 dir = motion.normalize();
        AttackType type = refine(baseType, dir, axis, contactBladeIndex);
        lastDecision = new Decision(desired, part, crossed, nearestFallback, animationName, colliders.length);
        if (Boolean.getBoolean("realisticdismemberment.debugHits")) {
            RealisticDismemberment.LOGGER.info("EF hit: animation={} phase={} pairs={} desired={} crossed={} actual={}{} weapon={} type={}",
                    animationName, phaseOrder, colliders.length, desired, crossed, part, nearestFallback ? " (nearest-zone approximation)" : "",
                    weapon, type);
        }
        return new HitInfo(part, contact, dir, type, force, weapon, attacker, nearestFallback ? this.name() + "-nearest" : this.name(), HitShape.POINT);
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
                Vec3 ax = new Vec3(half.x, 0, 0);
                Vec3 ay = new Vec3(0, half.y, 0);
                Vec3 az = new Vec3(0, 0, half.z);
                Vec3 axis;
                Vec3 s1;
                Vec3 s2;
                if (half.z >= half.x && half.z >= half.y) {
                    axis = az; s1 = ax; s2 = ay;
                } else if (half.y >= half.x) {
                    axis = ay; s1 = ax; s2 = az;
                } else {
                    axis = ax; s1 = ay; s2 = az;
                }
                // the base is the end nearer to the joint (the hand), the tip the far end
                Vec3 a = center.subtract(axis);
                Vec3 b = center.add(axis);
                return a.lengthSqr() <= b.lengthSqr() ? new Blade(a, b, s1, s2) : new Blade(b, a, s1, s2);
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
