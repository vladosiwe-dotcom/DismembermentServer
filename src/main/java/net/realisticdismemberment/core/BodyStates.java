package net.realisticdismemberment.core;

import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.registry.ModRegistries;
import org.jetbrains.annotations.Nullable;

/** Accessors for the body-state data attachment. */
public final class BodyStates {
    private BodyStates() {}

    /**
     * Gets (creating if needed) the state. For creatures excluded by {@link ParticipationPolicy} (players by default)
     * on the server, no state is ever attached: a detached, throw-away state is returned so callers stay safe.
     */
    public static BodyState get(LivingEntity entity) {
        if (!entity.level().isClientSide && !ParticipationPolicy.participates(entity)) {
            return new BodyState();
        }
        return entity.getData(ModRegistries.BODY_STATE.get());
    }

    /** Existing state or {@code null}; never creates one, so it is cheap to call every frame. */
    @Nullable
    public static BodyState peek(LivingEntity entity) {
        return entity.hasData(ModRegistries.BODY_STATE.get()) ? entity.getData(ModRegistries.BODY_STATE.get()) : null;
    }
}
