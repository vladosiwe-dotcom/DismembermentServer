package net.realisticdismemberment.combat.integration;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.entity.player.Player;

/** Registry of {@link CombatAdapter}s; integrations are asked first, the directional adapter owns everything else. */
public final class CombatAdapters {
    public static final CombatAdapter DIRECTIONAL = new CombatAdapter() {
        @Override
        public String name() {
            return "directional";
        }

        @Override
        public boolean owns(Player player) {
            return true;
        }

        @Override
        public boolean directional() {
            return true;
        }
    };

    private static final List<CombatAdapter> INTEGRATIONS = new CopyOnWriteArrayList<>();

    private CombatAdapters() {}

    public static void register(CombatAdapter adapter) {
        INTEGRATIONS.removeIf(a -> a.name().equals(adapter.name()));
        INTEGRATIONS.add(adapter);
    }

    public static CombatAdapter owner(Player player) {
        for (CombatAdapter adapter : INTEGRATIONS) {
            try {
                if (adapter.owns(player)) {
                    return adapter;
                }
            } catch (RuntimeException ignored) {
                // a broken integration never blocks combat
            }
        }
        return DIRECTIONAL;
    }
}
