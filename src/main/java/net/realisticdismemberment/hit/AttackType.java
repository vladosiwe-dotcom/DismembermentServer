package net.realisticdismemberment.hit;

/** Physical character of a blow; decides whether it cuts, crushes or punctures. */
public enum AttackType implements net.minecraft.util.StringRepresentable {
    /** Edged weapons: swords, axes, scythes. The only type that severs reliably. */
    SLASH(1.15F, 1.0F),
    /** Points: arrows, tridents, spears, daggers. High local damage, almost never severs. */
    PIERCE(1.0F, 0.12F),
    /** Fists, maces, pickaxes, falling. Breaks bones; severs only with extreme force. */
    BLUNT(0.9F, 0.15F),
    /** Explosions: spread damage over several parts and can tear limbs off. */
    EXPLOSIVE(1.0F, 0.6F),
    /** Fire, magic, poison and other damage with no physical point of contact. */
    OTHER(0.0F, 0.0F);

    private final float partDamageFactor;
    private final float severFactor;

    AttackType(float partDamageFactor, float severFactor) {
        this.partDamageFactor = partDamageFactor;
        this.severFactor = severFactor;
    }

    /** Multiplier applied to the damage taken by the struck body part. */
    public float partDamageFactor() {
        return this.partDamageFactor;
    }

    /** Multiplier applied to the configured sever chance. */
    public float severFactor() {
        return this.severFactor;
    }

    public static final com.mojang.serialization.Codec<AttackType> CODEC = net.minecraft.util.StringRepresentable.fromEnum(AttackType::values);

    @Override
    public String getSerializedName() {
        return this.name().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean isPhysical() {
        return this != OTHER;
    }
}
