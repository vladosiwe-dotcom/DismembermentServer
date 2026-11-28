package net.realisticdismemberment.adapter;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Slime;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Reserve system for creatures without a verified skeleton. Hits are still located (head, torso, legs, split by
 * height) so headshots and leg hits matter, but nothing is ever cut off and the model is never touched.
 */
public final class FallbackAdapter implements CreatureAdapter {
    public static final ResourceLocation ID = RealisticDismemberment.id("fallback");

    /** Whole-body zones only; arms are folded into the torso since their position is unknown. */
    private static final BodyLayout GENERIC = BodyLayout.builder(32.0F)
            .zone(BodyPart.HEAD, -6, 25, -6, 6, 32, 8)
            .zone(BodyPart.TORSO, -8, 10, -8, 8, 25, 8)
            .symmetric(BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG, 0, 0, -8, 8, 10, 8)
            .build();

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public int priority() {
        return Integer.MIN_VALUE;
    }

    @Override
    public boolean matches(LivingEntity entity) {
        return DismembermentConfig.FALLBACK_ZONES.get() && !(entity instanceof Slime)
                && entity.getBbHeight() >= 0.5F;
    }

    @Override
    public BodyLayout layout(LivingEntity entity) {
        return GENERIC;
    }

    @Override
    public boolean canSever(LivingEntity entity, BodyPart part) {
        return false;
    }

    @Override
    public boolean isVital(BodyPart part) {
        return false;
    }

    @Override
    public boolean canCrawl() {
        return false;
    }

    @Override
    public BloodType bloodType(LivingEntity entity) {
        if (entity instanceof net.minecraft.world.entity.animal.IronGolem) {
            return BloodType.METAL;
        }
        if (entity instanceof net.minecraft.world.entity.animal.SnowGolem) {
            return BloodType.SNOW;
        }
        if (entity.getType().is(net.minecraft.tags.EntityTypeTags.SKELETONS)) {
            return BloodType.BONE;
        }
        return entity.getType().is(net.minecraft.tags.EntityTypeTags.UNDEAD) ? BloodType.ROTTEN : BloodType.RED;
    }

    @Override
    public ResourceLocation anatomyProfile(LivingEntity entity) {
        return net.realisticdismemberment.anatomy.AnatomyProfiles.FALLBACK;
    }

    @Override
    public boolean supportsDismemberment() {
        return false;
    }
}
