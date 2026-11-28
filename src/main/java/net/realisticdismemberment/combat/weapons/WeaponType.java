package net.realisticdismemberment.combat.weapons;

/** Families of melee weapons with their own swing character. */
public enum WeaponType {
    SWORD, AXE, DAGGER, MACE, TRIDENT, HALBERD;

    public static WeaponType byName(String name) {
        for (WeaponType type : values()) {
            if (type.name().equalsIgnoreCase(name)) {
                return type;
            }
        }
        return null;
    }
}
