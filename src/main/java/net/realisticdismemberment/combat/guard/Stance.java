package net.realisticdismemberment.combat.guard;

import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponType;
import org.jetbrains.annotations.Nullable;

/**
 * How a fighter holds the weapon between blows. Each stance trades something for something, and the numbers depend on
 * the weapon: a sword in the defensive stance is the best parrying tool, an axe in the offensive stance smashes guards.
 * <ul>
 * <li>{@link #NEUTRAL}: the vanilla way, no changes.</li>
 * <li>{@link #OFFENSIVE}: weapon raised ready to strike — more damage and quicker wind-ups; but a worse block, a
 * shorter parry window and more damage taken.</li>
 * <li>{@link #DEFENSIVE}: point towards the enemy — a better block and a longer parry window; but less damage, slower
 * wind-ups, attacks cost more stamina and the fighter moves slower.</li>
 * </ul>
 */
public enum Stance {
    NEUTRAL, OFFENSIVE, DEFENSIVE;

    public static Stance byIndex(int i) {
        return i >= 0 && i < values().length ? values()[i] : NEUTRAL;
    }

    public Stance next() {
        return values()[(this.ordinal() + 1) % values().length];
    }

    /** The modifiers of a stance with a weapon. */
    public record Mods(float damage, float windup, float attackStamina, float block, float parryWindow, float incomingDamage,
                       float guardDamage, float speed) {
        static final Mods NONE = new Mods(1, 1, 1, 1, 1, 1, 1, 1);
    }

    public Mods mods(@Nullable WeaponCombatProfile profile) {
        if (profile == null) {
            return Mods.NONE; // a stance needs a weapon
        }
        WeaponType type = profile.type();
        return switch (this) {
            case NEUTRAL -> Mods.NONE;
            case OFFENSIVE -> switch (type) {
                // sword: fast, deadly cuts
                case SWORD -> new Mods(1.15F, 0.82F, 1.0F, 0.8F, 0.7F, 1.1F, 1.0F, 1.0F);
                // axe: heavy blows that break guards, but slow to recover the block
                case AXE -> new Mods(1.2F, 0.95F, 1.0F, 0.75F, 0.6F, 1.1F, 1.5F, 1.0F);
                case MACE -> new Mods(1.2F, 0.95F, 1.0F, 0.75F, 0.6F, 1.1F, 1.6F, 1.0F);
                case DAGGER -> new Mods(1.1F, 0.75F, 1.0F, 0.8F, 0.8F, 1.15F, 1.0F, 1.05F);
                default -> new Mods(1.12F, 0.88F, 1.0F, 0.8F, 0.7F, 1.1F, 1.15F, 1.0F);
            };
            case DEFENSIVE -> switch (type) {
                // sword: the parrying weapon
                case SWORD -> new Mods(0.85F, 1.12F, 1.2F, 1.15F, 1.6F, 1.0F, 1.0F, 0.9F);
                // axe: blocks with the haft well, parries poorly
                case AXE -> new Mods(0.88F, 1.1F, 1.2F, 1.25F, 1.15F, 1.0F, 1.0F, 0.9F);
                case HALBERD, TRIDENT -> new Mods(0.9F, 1.1F, 1.2F, 1.2F, 1.3F, 1.0F, 1.0F, 0.88F);
                default -> new Mods(0.88F, 1.12F, 1.2F, 1.15F, 1.35F, 1.0F, 1.0F, 0.9F);
            };
        };
    }
}
