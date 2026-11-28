package net.realisticdismemberment.weapon;

import net.realisticdismemberment.hit.AttackType;

/**
 * How a weapon acts on flesh, independent of its damage.
 *
 * @param type              how it strikes (cut, point, blunt)
 * @param cuttingEfficiency how well it cuts through limbs (1 = an ordinary diamond-grade sword edge, 0 = no edge).
 *                          Raises part damage of cutting blows and the chance to sever; damage alone does not.
 * @param known             false when the item has no data and was guessed (universal / unknown weapon)
 */
public record WeaponStats(AttackType type, float cuttingEfficiency, boolean known) {
    public static final WeaponStats BARE_HAND = new WeaponStats(AttackType.BLUNT, 0.0F, true);
    public static final WeaponStats UNKNOWN = new WeaponStats(AttackType.BLUNT, 0.1F, false);

    public WeaponStats withEfficiency(float efficiency) {
        return new WeaponStats(this.type, efficiency, this.known);
    }
}
