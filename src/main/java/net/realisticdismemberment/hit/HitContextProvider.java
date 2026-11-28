package net.realisticdismemberment.hit;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyState;
import org.jetbrains.annotations.Nullable;

/**
 * Extension point for combat systems. A provider inspects an incoming damage event and, if it recognises the
 * source, returns where and how the target was struck. Providers are queried in descending priority; the first
 * non-null answer wins. The built-in vanilla provider (priority 0) handles everything no one else claims.
 * <p>
 * Called on the logical server only.
 */
public interface HitContextProvider {
    String name();

    int priority();

    /**
     * True when this provider owns the damage source: if it then returns no hit, the hit stays unlocated (no part damage,
     * no dismemberment) instead of being passed on to a lower provider that would guess the part another way.
     */
    default boolean claims(DamageSource source) {
        return false;
    }

    @Nullable
    HitInfo resolve(LivingEntity target, DamageSource source, float amount, CreatureAdapter adapter, BodyState state, BodyFrame frame);
}
