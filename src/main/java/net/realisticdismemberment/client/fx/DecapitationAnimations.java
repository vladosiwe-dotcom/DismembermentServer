package net.realisticdismemberment.client.fx;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Client side of the decapitation sequence: from the decapitating blow until the server reports the separation,
 * the head stays on the body and visibly tilts off the neck along the blow. Timing follows the server's ticks
 * (game time), not the frame rate.
 */
public final class DecapitationAnimations {
    private record Anim(long startTick, int ticks, Vec3 direction) {}

    private static final Map<Integer, Anim> ACTIVE = new HashMap<>();

    private DecapitationAnimations() {}

    public static void start(int entityId, Vec3 direction, int ticks) {
        if (Minecraft.getInstance().level == null || ticks <= 0) {
            return;
        }
        ACTIVE.put(entityId, new Anim(Minecraft.getInstance().level.getGameTime(), ticks, direction));
    }

    /** The server spawned the head: stop drawing it on the body. */
    public static void separated(int entityId) {
        ACTIVE.remove(entityId);
    }

    /** Progress 0..1 of the separation, or -1 when the entity's head is not separating. */
    public static float progress(LivingEntity entity, float partialTick) {
        Anim anim = ACTIVE.get(entity.getId());
        if (anim == null) {
            return -1.0F;
        }
        float elapsed = entity.level().getGameTime() - anim.startTick() + partialTick;
        if (elapsed > anim.ticks() + 10) {
            ACTIVE.remove(entity.getId()); // the separation packet was lost: never keep a cut head forever
            return -1.0F;
        }
        return Math.min(1.0F, elapsed / anim.ticks());
    }

    public static Vec3 direction(LivingEntity entity) {
        Anim anim = ACTIVE.get(entity.getId());
        return anim == null ? Vec3.ZERO : anim.direction();
    }

    public static void clear() {
        ACTIVE.clear();
    }
}
