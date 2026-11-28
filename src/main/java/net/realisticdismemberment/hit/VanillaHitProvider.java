package net.realisticdismemberment.hit;

import java.util.Set;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import org.jetbrains.annotations.Nullable;

/**
 * Locates hits from vanilla information only: the attacker's eye ray, projectile trajectories, explosion
 * centres and falls. Used whenever no combat mod claims the damage, so the mod is fully functional without
 * Epic Fight.
 */
public final class VanillaHitProvider implements HitContextProvider {
    public static final VanillaHitProvider INSTANCE = new VanillaHitProvider();
    private static final double MELEE_RAY_LENGTH = 8.0;

    private VanillaHitProvider() {}

    @Override
    public String name() {
        return "vanilla";
    }

    @Override
    public int priority() {
        return 0;
    }

    @Override
    @Nullable
    public HitInfo resolve(LivingEntity target, DamageSource source, float amount, CreatureAdapter adapter, BodyState state, BodyFrame frame) {
        Set<BodyPart> missing = state.severedParts();
        Entity direct = source.getDirectEntity();
        Entity causing = source.getEntity();
        float force = 1.0F + amount / 10.0F;

        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            Vec3 origin = source.getSourcePosition() != null ? source.getSourcePosition()
                    : direct != null ? direct.position() : target.position();
            Vec3 center = target.getBoundingBox().getCenter();
            Vec3 dir = center.subtract(origin);
            if (dir.lengthSqr() < 1.0E-4) {
                dir = new Vec3(0, 1, 0);
            }
            BodyPart part = frame.locate(origin, dir, center, missing);
            return new HitInfo(part, frame.entryPoint(part, origin, dir), dir.normalize(), AttackType.EXPLOSIVE,
                    force * 1.5F, ItemStack.EMPTY, causing, this.name(), HitShape.BLAST);
        }

        if (source.is(DamageTypeTags.IS_FALL)) {
            BodyPart leg = state.isMissing(BodyPart.RIGHT_LEG) ? BodyPart.LEFT_LEG : BodyPart.RIGHT_LEG;
            return new HitInfo(leg, target.position(), new Vec3(0, -1, 0), AttackType.BLUNT, force,
                    ItemStack.EMPTY, null, this.name(), HitShape.FALL);
        }

        if (source.is(DamageTypes.FALLING_ANVIL) || source.is(DamageTypes.FALLING_BLOCK) || source.is(DamageTypes.FALLING_STALACTITE)) {
            Vec3 top = new Vec3(target.getX(), target.getBoundingBox().maxY + 0.5, target.getZ());
            Vec3 down = new Vec3(0, -1, 0);
            BodyPart part = frame.locate(top, down, top, missing);
            AttackType type = source.is(DamageTypes.FALLING_STALACTITE) ? AttackType.PIERCE : AttackType.BLUNT;
            return new HitInfo(part, frame.entryPoint(part, top, down), down, type, force * 1.5F, ItemStack.EMPTY,
                    causing, this.name(), HitShape.POINT);
        }

        if (direct instanceof Projectile && !net.realisticdismemberment.config.DismembermentConfig.PROJECTILES_ENABLED.get()) {
            return null;
        }
        if (direct instanceof Projectile projectile && source.is(DamageTypeTags.IS_PROJECTILE)) {
            Vec3 motion = projectile.getDeltaMovement();
            Vec3 pos = projectile.position();
            if (motion.lengthSqr() < 1.0E-4) {
                motion = target.getBoundingBox().getCenter().subtract(pos);
            }
            Vec3 rayOrigin = pos.subtract(motion.normalize().scale(2.0));
            BodyPart part = frame.locate(rayOrigin, motion, pos, missing);
            AttackType type = projectile instanceof AbstractArrow || projectile instanceof ThrownTrident ? AttackType.PIERCE : AttackType.BLUNT;
            ItemStack weapon = projectile instanceof AbstractArrow arrow ? arrow.getPickupItemStackOrigin() : ItemStack.EMPTY;
            float speedForce = (float) motion.length();
            return new HitInfo(part, frame.entryPoint(part, rayOrigin, motion), motion.normalize(), type,
                    Math.max(force, speedForce), weapon, causing, this.name(), HitShape.POINT);
        }

        if (direct instanceof LivingEntity attacker && direct == causing) {
            return this.melee(target, attacker, source, force, frame, missing);
        }

        // thorns, magic, fire, drowning, starvation, wither, poison, void...: no point of contact
        return null;
    }

    private HitInfo melee(LivingEntity target, LivingEntity attacker, DamageSource source, float force, BodyFrame frame, Set<BodyPart> missing) {
        Vec3 origin;
        Vec3 dir;
        if (attacker instanceof Player player) {
            // players aim with the camera: follow their actual crosshair ray
            origin = player.getEyePosition();
            dir = player.getViewVector(1.0F);
        } else {
            // mobs strike at their own arm height, so a short attacker hits low and a tall one hits high
            double armHeight = attacker.getY() + attacker.getBbHeight() * 0.72;
            AABB box = target.getBoundingBox();
            double aimY = Mth.clamp(armHeight, box.minY + box.getYsize() * 0.08, box.maxY - box.getYsize() * 0.05);
            origin = new Vec3(attacker.getX(), armHeight, attacker.getZ());
            Vec3 aim = new Vec3(target.getX(), aimY, target.getZ());
            dir = aim.subtract(origin);
            if (dir.lengthSqr() < 1.0E-4) {
                dir = attacker.getLookAngle();
            }
        }
        Vec3 end = origin.add(dir.normalize().scale(MELEE_RAY_LENGTH));
        Vec3 surface = target.getBoundingBox().inflate(target.getPickRadius() + 0.3).clip(origin, end)
                .orElse(target.getBoundingBox().getCenter());
        BodyPart part = frame.locate(origin, dir, surface, missing);

        ItemStack weapon = source.getWeaponItem() != null ? source.getWeaponItem() : attacker.getMainHandItem();
        AttackType type = WeaponClassifier.classify(weapon);
        if (weapon.isEmpty() && (attacker instanceof Animal || attacker instanceof Spider)) {
            type = AttackType.PIERCE; // bites and fangs
        }
        return new HitInfo(part, frame.entryPoint(part, origin, dir), dir.normalize(), type, force, weapon,
                attacker, this.name(), HitShape.POINT);
    }
}
