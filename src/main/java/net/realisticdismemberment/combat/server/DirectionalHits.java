package net.realisticdismemberment.combat.server;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitContextProvider;
import net.realisticdismemberment.hit.HitInfo;
import org.jetbrains.annotations.Nullable;

/**
 * The blade contact the server's swing simulation found, handed to the normal damage pipeline. While the server makes
 * the attacking player hit a creature (vanilla {@link Player#attack}), this provider answers "where was it hit" with the
 * real contact, the wind-up charge scales the damage, and vanilla sweep attacks are suppressed (the sweep would damage
 * creatures the blade never touched). Everything else is the mod's usual processing in
 * {@link net.realisticdismemberment.core.DismembermentCore} and {@link net.realisticdismemberment.core.DamageProcessor}.
 */
public final class DirectionalHits implements HitContextProvider {
    public static final DirectionalHits INSTANCE = new DirectionalHits();

    private record Current(LivingEntity attacker, LivingEntity target, @Nullable HitInfo hit, float damageScale, boolean heavy) {}

    @Nullable
    private static Current current;
    private static float dealt;
    /** What a guard did to the current strike ("blocked", "parried", "broke"), set by the guard system, or null. */
    @Nullable
    private static String guardOutcome;

    private DirectionalHits() {}

    /** Runs {@code attack} with the contact registered; returns the damage the target actually took. */
    public static float strike(LivingEntity attacker, LivingEntity target, @Nullable HitInfo hit, float damageScale, Runnable attack) {
        return strike(attacker, target, hit, damageScale, false, attack);
    }

    public static float strike(LivingEntity attacker, LivingEntity target, @Nullable HitInfo hit, float damageScale, boolean heavy, Runnable attack) {
        Current previous = current;
        current = new Current(attacker, target, hit, damageScale, heavy);
        dealt = 0.0F;
        guardOutcome = null;
        try {
            attack.run();
            return dealt;
        } finally {
            current = previous;
        }
    }

    /** The blade contact of the strike being dealt to {@code target} by {@code source}, if this is a directional strike. */
    @Nullable
    public static HitInfo currentHit(LivingEntity target, DamageSource source) {
        return matches(target, source) ? current.hit() : null;
    }

    public static boolean currentHeavy(LivingEntity target, DamageSource source) {
        return matches(target, source) && current.heavy();
    }

    public static void reportGuard(String outcome) {
        guardOutcome = outcome;
    }

    /** What the defender's guard did to the last strike ({@code null} if it was not guarded). */
    @Nullable
    public static String lastGuardOutcome() {
        return guardOutcome;
    }

    public static boolean striking(LivingEntity attacker) {
        return current != null && current.attacker() == attacker;
    }

    private static boolean matches(LivingEntity target, DamageSource source) {
        Current c = current;
        return c != null && c.target() == target && source.getEntity() == c.attacker() && source.getDirectEntity() == c.attacker();
    }

    @Override
    public String name() {
        return "directional";
    }

    @Override
    public int priority() {
        // before other providers; directional contacts are
        // vanilla player attacks, so the order never matters for them, and the vanilla provider (0) comes after
        return 90;
    }

    @Override
    @Nullable
    public HitInfo resolve(LivingEntity target, DamageSource source, float amount, CreatureAdapter adapter, BodyState state, BodyFrame frame) {
        if (!matches(target, source) || current.hit() == null || state.isMissing(current.hit().part())) {
            return null;
        }
        return current.hit();
    }

    /** First of all damage handlers: the guard ({@code HIGH}) must see the blow's real damage, multipliers applied. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncoming(LivingIncomingDamageEvent event) {
        if (matches(event.getEntity(), event.getSource())) {
            event.setAmount(event.getAmount() * current.damageScale());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (matches(event.getEntity(), event.getSource())) {
            dealt += event.getNewDamage();
        }
    }

    /** A heavy blow is the big hit already: no vanilla critical on top; other directional crits are milder. */
    @SubscribeEvent
    public static void onCritical(net.neoforged.neoforge.event.entity.player.CriticalHitEvent event) {
        Current c = current;
        if (c == null || c.attacker() != event.getEntity() || !event.isCriticalHit()) {
            return;
        }
        if (c.heavy()) {
            event.setCriticalHit(false);
        } else {
            event.setDamageMultiplier(Math.min(event.getDamageMultiplier(),
                    net.realisticdismemberment.config.DismembermentConfig.DIRECTIONAL_CRIT_MULTIPLIER.get().floatValue()));
        }
    }

    @SubscribeEvent
    public static void onSweep(SweepAttackEvent event) {
        if (striking(event.getEntity())) {
            event.setSweeping(false);
        }
    }
}
