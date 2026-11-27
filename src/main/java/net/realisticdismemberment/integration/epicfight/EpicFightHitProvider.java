package net.realisticdismemberment.integration.epicfight;

import java.lang.reflect.Field;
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
 * Epic Fight attacks arrive as {@link EpicFightDamageSource}s that carry the attack animation, the weapon and the
 * impact. The current animation phase names the joint the weapon collider is bound to; posing the attacker's
 * armature at the current and previous animation time gives the world position of the weapon (the collider's
 * centre) and its swing direction. That swept path is then cast through the target's body zones, so the struck
 * part follows the real trajectory of the blade, not a random pick.
 */
public final class EpicFightHitProvider implements HitContextProvider {
    @Nullable
    private static final Field COLLIDER_CENTER = findColliderCenter();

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

        Vec3 now;
        Vec3 before;
        if (joint == null || armature == null || joint.equals(armature.rootJoint)) {
            // whole-body attacks (charges, shield bashes): the attacker's body is the weapon
            now = attacker.getBoundingBox().getCenter();
            before = now.subtract(attacker.getLookAngle());
        } else {
            Vec3 center = colliderCenter(collider);
            now = weaponPosition(patch, attack, armature, joint, center, time);
            before = weaponPosition(patch, attack, armature, joint, center, prevTime);
        }
        Vec3 swing = now.subtract(before);
        if (swing.lengthSqr() < 1.0E-4) {
            swing = target.getBoundingBox().getCenter().subtract(attacker.getEyePosition());
        }
        Vec3 dir = swing.normalize();
        Vec3 rayOrigin = now.subtract(dir.scale(1.5));
        BodyPart part = frame.locate(rayOrigin, dir, now, state.severedParts());

        ItemStack weapon = efSource.getUsedItem();
        AttackType type = classify(weapon);
        float force = Math.max(1.0F + amount / 10.0F, efSource.calculateImpact() * stunFactor(efSource.getStunType()));
        return new HitInfo(part, frame.entryPoint(part, rayOrigin, dir), dir, type, force, weapon, attacker, this.name(), HitShape.POINT);
    }

    /** World position of a point in the given joint's space at an animation time (same maths as Epic Fight's colliders). */
    private static Vec3 weaponPosition(LivingEntityPatch<?> patch, AttackAnimation attack, Armature armature, Joint joint, Vec3 local, float time) {
        Pose pose = attack.getPoseByTime(patch, time, 1.0F);
        OpenMatrix4f transform = armature.getBoundTransformFor(pose, joint);
        LivingEntity entity = patch.getOriginal();
        OpenMatrix4f toWorld = OpenMatrix4f.createTranslation(-(float) entity.getX(), (float) entity.getY(), -(float) entity.getZ());
        transform.mulFront(toWorld.mulBack(patch.getModelMatrix(1.0F)));
        Vec3 c = OpenMatrix4f.transform(transform, local);
        // Epic Fight model space mirrors X and Z relative to world space
        return new Vec3(-c.x, c.y, -c.z);
    }

    private static Vec3 colliderCenter(@Nullable Collider collider) {
        if (collider != null && COLLIDER_CENTER != null) {
            try {
                Object value = COLLIDER_CENTER.get(collider);
                if (value instanceof Vec3 vec) {
                    return vec;
                }
            } catch (IllegalAccessException ignored) {
                // fall through to the joint origin
            }
        }
        return Vec3.ZERO;
    }

    @Nullable
    private static Field findColliderCenter() {
        try {
            Field field = Collider.class.getDeclaredField("modelCenter");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            RealisticDismemberment.LOGGER.warn("Epic Fight collider centre not accessible; using the weapon joint position instead", e);
            return null;
        }
    }

    private static AttackType classify(ItemStack weapon) {
        if (weapon.is(WeaponClassifier.SLASHING) || weapon.is(WeaponClassifier.PIERCING) || weapon.is(WeaponClassifier.BLUNT)) {
            return WeaponClassifier.classify(weapon);
        }
        WeaponCategory category = EpicFightCapabilities.getItemStackCapability(weapon).getWeaponCategory();
        if (category instanceof CapabilityItem.WeaponCategories known) {
            return switch (known) {
                case SWORD, LONGSWORD, TACHI, UCHIGATANA, GREATSWORD, AXE, DAGGER, HOE -> AttackType.SLASH;
                case SPEAR, TRIDENT, RANGED -> AttackType.PIERCE;
                case FIST, PICKAXE, SHOVEL, SHIELD -> AttackType.BLUNT;
                case NOT_WEAPON -> WeaponClassifier.classify(weapon);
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
