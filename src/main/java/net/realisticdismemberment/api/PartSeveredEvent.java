package net.realisticdismemberment.api;

import java.util.Set;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.hit.HitInfo;

/** Posted (server side) after a body part was cut off. {@link #getSegments()} lists everything that came off. */
public class PartSeveredEvent extends LivingEvent {
    private final BodyPart part;
    private final Set<BodyPart> segments;
    private final HitInfo hit;

    public PartSeveredEvent(LivingEntity entity, BodyPart part, Set<BodyPart> segments, HitInfo hit) {
        super(entity);
        this.part = part;
        this.segments = Set.copyOf(segments);
        this.hit = hit;
    }

    public BodyPart getPart() {
        return this.part;
    }

    public Set<BodyPart> getSegments() {
        return this.segments;
    }

    public HitInfo getHit() {
        return this.hit;
    }
}
