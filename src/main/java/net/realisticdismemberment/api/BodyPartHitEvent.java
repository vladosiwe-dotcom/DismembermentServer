package net.realisticdismemberment.api;

import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.realisticdismemberment.hit.HitInfo;

/**
 * Posted on {@link net.neoforged.neoforge.common.NeoForge#EVENT_BUS} (server side) when a located hit is about to
 * be applied to a creature's body parts. Cancel it to keep the health damage but skip all body-part effects.
 */
public class BodyPartHitEvent extends LivingEvent implements ICancellableEvent {
    private final HitInfo hit;
    private final float damage;

    public BodyPartHitEvent(LivingEntity entity, HitInfo hit, float damage) {
        super(entity);
        this.hit = hit;
        this.damage = damage;
    }

    public HitInfo getHit() {
        return this.hit;
    }

    /** Health damage actually taken by the creature. */
    public float getDamage() {
        return this.damage;
    }
}
