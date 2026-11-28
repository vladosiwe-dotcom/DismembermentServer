package net.realisticdismemberment.hit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyState;
import org.jetbrains.annotations.Nullable;

/** Runs the registered {@link HitContextProvider}s in priority order. */
public final class HitResolver {
    private static final List<HitContextProvider> PROVIDERS = new CopyOnWriteArrayList<>(List.of(VanillaHitProvider.INSTANCE));

    private static final boolean DEBUG = Boolean.getBoolean("realisticdismemberment.debugHits");

    private HitResolver() {}

    public static void register(HitContextProvider provider) {
        List<HitContextProvider> sorted = new ArrayList<>(PROVIDERS);
        sorted.removeIf(p -> p.name().equals(provider.name()));
        sorted.add(provider);
        sorted.sort(Comparator.comparingInt(HitContextProvider::priority).reversed());
        PROVIDERS.clear();
        PROVIDERS.addAll(sorted);
    }

    public static List<HitContextProvider> providers() {
        return List.copyOf(PROVIDERS);
    }

    @Nullable
    public static HitInfo resolve(LivingEntity target, DamageSource source, float amount, CreatureAdapter adapter, BodyState state, boolean prone) {
        BodyFrame frame = BodyFrame.of(target, adapter.layout(target), prone);
        for (HitContextProvider provider : PROVIDERS) {
            try {
                HitInfo info = provider.resolve(target, source, amount, adapter, state, frame);
                if (info != null) {
                    return info;
                }
                if (provider.claims(source)) {
                    // the owning combat system could not locate this hit: no guess from another provider
                    if (DEBUG) {
                        RealisticDismemberment.LOGGER.info("[hit] {} claims {} but located no part: no dismemberment for this hit", provider.name(), source);
                    }
                    return null;
                }
            } catch (RuntimeException e) {
                // a broken integration must never break combat; fall through to the next provider unless it owns the source
                RealisticDismemberment.LOGGER.error("Hit provider '{}' failed, skipping it for this hit", provider.name(), e);
                if (provider.claims(source)) {
                    return null;
                }
            }
        }
        return null;
    }
}
