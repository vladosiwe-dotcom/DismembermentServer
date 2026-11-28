package net.realisticdismemberment.hit;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.realisticdismemberment.RealisticDismemberment;

/** Decides the {@link AttackType} of a melee weapon from data-driven item tags with vanilla tags as defaults. */
public final class WeaponClassifier {
    public static final TagKey<Item> SLASHING = TagKey.create(Registries.ITEM, RealisticDismemberment.id("slashing_weapons"));
    public static final TagKey<Item> PIERCING = TagKey.create(Registries.ITEM, RealisticDismemberment.id("piercing_weapons"));
    public static final TagKey<Item> BLUNT = TagKey.create(Registries.ITEM, RealisticDismemberment.id("blunt_weapons"));

    private WeaponClassifier() {}

    /** The mod's own data-pack tags only, or null when the item carries none of them. */
    @org.jetbrains.annotations.Nullable
    public static AttackType classifyTagsOnly(ItemStack stack) {
        if (stack.is(SLASHING)) {
            return AttackType.SLASH;
        }
        if (stack.is(PIERCING)) {
            return AttackType.PIERCE;
        }
        if (stack.is(BLUNT)) {
            return AttackType.BLUNT;
        }
        return null;
    }

    /** Attack type of a melee weapon; see {@link net.realisticdismemberment.weapon.WeaponStatsRegistry} for full stats. */
    public static AttackType classify(ItemStack stack) {
        if (!stack.isEmpty() && classifyTagsOnly(stack) == null) {
            return net.realisticdismemberment.weapon.WeaponStatsRegistry.base(stack).type();
        }
        return classifyLegacy(stack);
    }

    private static AttackType classifyLegacy(ItemStack stack) {
        if (stack.isEmpty()) {
            return AttackType.BLUNT;
        }
        // explicit mod tags take precedence so packs can reclassify anything
        if (stack.is(SLASHING)) {
            return AttackType.SLASH;
        }
        if (stack.is(PIERCING)) {
            return AttackType.PIERCE;
        }
        if (stack.is(BLUNT)) {
            return AttackType.BLUNT;
        }
        if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.HOES) || stack.is(Items.SHEARS)) {
            return AttackType.SLASH;
        }
        if (stack.getItem() instanceof TridentItem || stack.is(ItemTags.PICKAXES)) {
            return AttackType.PIERCE;
        }
        if (stack.getItem() instanceof MaceItem || stack.is(ItemTags.SHOVELS)) {
            return AttackType.BLUNT;
        }
        return AttackType.BLUNT;
    }
}
