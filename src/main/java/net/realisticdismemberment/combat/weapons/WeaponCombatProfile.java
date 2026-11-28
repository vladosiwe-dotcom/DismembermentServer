package net.realisticdismemberment.combat.weapons;

import net.realisticdismemberment.hit.AttackType;

/**
 * How a weapon is swung in directional combat. Cutting power (material, sharpness, wear) is not here: it stays in
 * {@link net.realisticdismemberment.weapon.WeaponStatsRegistry}, used by the one sever formula.
 *
 * @param type            weapon family
 * @param bladeLength     length of the striking part beyond the hand, blocks
 * @param arc             half angle of a slash, degrees (the blade sweeps from -arc to +arc around the aim)
 * @param windupScale     multiplier of the configured wind-up times
 * @param activeScale     multiplier of the configured active (damage) time
 * @param recoveryScale   multiplier of the configured recovery time
 * @param damageScale     multiplier of the vanilla attack damage of a fully charged swing
 * @param force           impact force of a fully charged swing (1 = ordinary blow)
 * @param canSlash        slashes allowed
 * @param canStab         thrusts allowed
 * @param slashType       physical type of slashes (SLASH, or BLUNT for maces)
 */
public record WeaponCombatProfile(WeaponType type, float bladeLength, float arc, float windupScale, float activeScale,
                                  float recoveryScale, float damageScale, float force, boolean canSlash, boolean canStab,
                                  AttackType slashType) {
    /** Distance from the eye the tip reaches (hand offset plus blade). */
    public float reach() {
        return 0.45F + this.bladeLength;
    }

    public static WeaponCombatProfile defaults(WeaponType type) {
        return switch (type) {
            case SWORD -> new WeaponCombatProfile(type, 2.25F, 75.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, true, true, AttackType.SLASH);
            case AXE -> new WeaponCombatProfile(type, 2.15F, 70.0F, 1.2F, 1.15F, 1.4F, 1.1F, 1.35F, true, false, AttackType.SLASH);
            case DAGGER -> new WeaponCombatProfile(type, 1.6F, 60.0F, 0.6F, 0.7F, 0.6F, 0.8F, 0.7F, true, true, AttackType.SLASH);
            case MACE -> new WeaponCombatProfile(type, 2.0F, 70.0F, 1.25F, 1.2F, 1.4F, 1.05F, 1.6F, true, false, AttackType.BLUNT);
            case TRIDENT -> new WeaponCombatProfile(type, 2.75F, 55.0F, 1.1F, 1.0F, 1.15F, 1.0F, 1.1F, true, true, AttackType.SLASH);
            case HALBERD -> new WeaponCombatProfile(type, 3.0F, 80.0F, 1.35F, 1.3F, 1.5F, 1.15F, 1.5F, true, true, AttackType.SLASH);
        };
    }

    public WeaponCombatProfile withType(WeaponType newType) {
        return new WeaponCombatProfile(newType, this.bladeLength, this.arc, this.windupScale, this.activeScale, this.recoveryScale,
                this.damageScale, this.force, this.canSlash, this.canStab, this.slashType);
    }
}
