package net.realisticdismemberment.combat.guard;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Guarding mobs. An armed melee mob (holding a sword, axe, mace, trident or halberd) that sees a player wind up an
 * attack at it — the player within its reach and looking at it — may raise its guard after a reaction time
 * ({@code mobBlockChance}), or wait and raise it just as the blow is released, parrying it ({@code mobParryChance}).
 * It turns its head to the attacker, holds the guard until the swing is over, spends stamina on what it blocks and is
 * staggered when the guard breaks, like a player. A guarding mob does not strike.
 */
public final class MobGuard {
    private record Plan(Player attacker, boolean parry, long raiseAt, long lowerAt) {}

    private static final Map<Mob, Plan> PLANS = new WeakHashMap<>();
    /** Fixed decisions for tests: null = random. */
    public static Boolean forcedBlock;
    public static Boolean forcedParry;

    private MobGuard() {}

    private static boolean enabled() {
        return Guard.active() && DismembermentConfig.MOBS_GUARD.get();
    }

    /** A player started winding up: mobs it is going for decide how to meet it. */
    public static void onWindup(Player attacker) {
        if (!enabled()) {
            return;
        }
        long now = attacker.level().getGameTime();
        Vec3 eye = attacker.getEyePosition();
        Vec3 look = attacker.getViewVector(1.0F);
        for (Mob mob : attacker.level().getEntitiesOfClass(Mob.class, new AABB(eye, eye).inflate(5.0), m -> m.isAlive() && Guard.canGuard(m))) {
            Vec3 to = mob.getBoundingBox().getCenter().subtract(eye);
            double angle = Math.toDegrees(Math.acos(Mth.clamp(to.normalize().dot(look), -1.0, 1.0)));
            if (to.length() > 4.5 || angle > 35.0 || PLANS.containsKey(mob)) {
                continue;
            }
            float roll = mob.getRandom().nextFloat();
            double blockChance = DismembermentConfig.MOB_BLOCK_CHANCE.get();
            double parryChance = Math.min(blockChance, DismembermentConfig.MOB_PARRY_CHANCE.get());
            boolean block = forcedBlock != null ? forcedBlock : roll < blockChance;
            boolean parry = forcedParry != null ? forcedParry : roll < parryChance;
            if (!block && !parry) {
                continue;
            }
            int reaction = 4 + mob.getRandom().nextInt(4);
            // a parry waits for the release (see onRelease); a block goes up after the reaction time
            PLANS.put(mob, new Plan(attacker, parry, parry ? Long.MAX_VALUE : now + reaction, now + 60));
        }
    }

    /** The attack is released: mobs waiting to parry raise their guard now, inside the parry window. */
    public static void onRelease(Player attacker, long activeEnd) {
        if (!enabled()) {
            return;
        }
        long now = attacker.level().getGameTime();
        PLANS.replaceAll((mob, plan) -> plan.attacker() != attacker ? plan
                : new Plan(attacker, plan.parry(), plan.parry() ? now : plan.raiseAt(), activeEnd + 8));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PLANS.isEmpty()) {
            return;
        }
        var it = PLANS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Mob mob = e.getKey();
            Plan plan = e.getValue();
            long now = mob.level().getGameTime();
            if (!mob.isAlive() || !plan.attacker().isAlive()) {
                Guard.setBlocking(mob, false);
                it.remove();
                continue;
            }
            // face the attacker so the guard covers it
            mob.getLookControl().setLookAt(plan.attacker(), 60.0F, 60.0F);
            Vec3 d = plan.attacker().getEyePosition().subtract(mob.getEyePosition());
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            mob.setYHeadRot(yaw);
            mob.yHeadRotO = yaw;
            if (now >= plan.raiseAt() && now < plan.lowerAt() && !Guard.isBlocking(mob)) {
                Guard.setBlocking(mob, true);
            }
            if (now >= plan.lowerAt()) {
                Guard.setBlocking(mob, false);
                it.remove();
            }
        }
    }

    public static boolean planned(Mob mob) {
        return PLANS.containsKey(mob);
    }
}
