package net.realisticdismemberment.hit;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.bodypart.BodyPart;
import org.jetbrains.annotations.Nullable;

/**
 * Fully resolved hit: which segment was struck, where, from which direction, with what and how hard.
 *
 * @param part      struck segment
 * @param point     world-space contact point
 * @param direction normalised world-space direction of the blow (attacker to target / swing direction)
 * @param type      physical character of the blow
 * @param force     impact strength; 1.0 is an ordinary hit, Epic Fight impact and knockback raise it
 * @param weapon    item that delivered the blow (may be empty)
 * @param attacker  causing entity, if any
 * @param source    which provider produced the hit ("vanilla", "epicfight", ...), for debugging
 * @param shape     how the damage is distributed over the body
 */
public record HitInfo(BodyPart part, Vec3 point, Vec3 direction, AttackType type, float force,
                      ItemStack weapon, @Nullable Entity attacker, String source, HitShape shape) {

    public HitInfo withPart(BodyPart newPart) {
        return new HitInfo(newPart, this.point, this.direction, this.type, this.force, this.weapon, this.attacker, this.source, this.shape);
    }
}
