package net.realisticdismemberment.adapter;

import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyLayout;

/** Configurable adapter for bipeds with two arms, two legs and a head. */
public final class HumanoidAdapter implements CreatureAdapter {
    private final ResourceLocation id;
    private final int priority;
    private final Predicate<LivingEntity> predicate;
    private final BooleanSupplier enabled;
    private final BodyLayout layout;
    private final Function<LivingEntity, BloodType> blood;
    private final boolean armlessAttack;
    private final net.minecraft.resources.ResourceLocation profile;

    private HumanoidAdapter(Builder builder) {
        this.id = builder.id;
        this.priority = builder.priority;
        this.predicate = builder.predicate;
        this.enabled = builder.enabled;
        this.layout = builder.layout;
        this.blood = builder.blood;
        this.armlessAttack = builder.armlessAttack;
        this.profile = builder.profile;
    }

    @Override
    public net.minecraft.resources.ResourceLocation anatomyProfile(LivingEntity entity) {
        return this.profile;
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public int priority() {
        return this.priority;
    }

    @Override
    public boolean matches(LivingEntity entity) {
        return this.enabled.getAsBoolean() && this.predicate.test(entity);
    }

    @Override
    public BodyLayout layout(LivingEntity entity) {
        return this.layout;
    }

    @Override
    public boolean canAttackWithoutArms() {
        return this.armlessAttack;
    }

    @Override
    public BloodType bloodType(LivingEntity entity) {
        return this.blood.apply(entity);
    }

    public static Builder builder(ResourceLocation id, Predicate<LivingEntity> predicate) {
        return new Builder(id, predicate);
    }

    public static final class Builder {
        private final ResourceLocation id;
        private final Predicate<LivingEntity> predicate;
        private int priority = 50;
        private BooleanSupplier enabled = () -> true;
        private BodyLayout layout = BodyLayout.BIPED;
        private Function<LivingEntity, BloodType> blood = e -> BloodType.RED;
        private boolean armlessAttack;
        private net.minecraft.resources.ResourceLocation profile = net.realisticdismemberment.anatomy.AnatomyProfiles.HUMANOID;

        public Builder profile(net.minecraft.resources.ResourceLocation profile) {
            this.profile = profile;
            return this;
        }

        private Builder(ResourceLocation id, Predicate<LivingEntity> predicate) {
            this.id = id;
            this.predicate = predicate;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        public Builder enabledWhen(BooleanSupplier enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder layout(BodyLayout layout) {
            this.layout = layout;
            return this;
        }

        public Builder blood(BloodType type) {
            this.blood = e -> type;
            return this;
        }

        public Builder blood(Function<LivingEntity, BloodType> blood) {
            this.blood = blood;
            return this;
        }

        public Builder attacksWithoutArms() {
            this.armlessAttack = true;
            return this;
        }

        public HumanoidAdapter build() {
            return new HumanoidAdapter(this);
        }
    }
}
