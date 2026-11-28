package net.realisticdismemberment.combat.weapons;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.TridentItem;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.hit.AttackType;
import org.jetbrains.annotations.Nullable;

/**
 * Chooses the {@link WeaponCombatProfile} of a held item. Order: a data pack entry for the item, a data pack entry
 * for one of its tags, the mod's family tags ({@code realisticdismemberment:daggers}, {@code halberds}, ...), then
 * vanilla classes and tags (swords, axes, maces, tridents). Items with none of these are not directional weapons
 * (fists, tools, blocks): they keep the vanilla attack.
 * <p>
 * Data packs: {@code data/<ns>/realisticdismemberment/combat_profiles/<name>.json} with {@code "items"} and/or
 * {@code "tags"} lists, {@code "type"} and any profile field to override ({@code blade_length}, {@code arc},
 * {@code windup_scale}, {@code active_scale}, {@code recovery_scale}, {@code damage_scale}, {@code force},
 * {@code can_slash}, {@code can_stab}, {@code slash_type}).
 */
public final class WeaponProfileRegistry extends SimpleJsonResourceReloadListener {
    public static final TagKey<Item> DAGGERS = tag("daggers");
    public static final TagKey<Item> HALBERDS = tag("halberds");
    public static final TagKey<Item> MACES = tag("maces");
    public static final TagKey<Item> SPEARS = tag("spears");

    private static final Map<Item, WeaponCombatProfile> BY_ITEM = new HashMap<>();
    private static final Map<TagKey<Item>, WeaponCombatProfile> BY_TAG = new HashMap<>();

    public WeaponProfileRegistry() {
        super(new com.google.gson.Gson(), "realisticdismemberment/combat_profiles");
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, RealisticDismemberment.id(path));
    }

    @Nullable
    public static WeaponCombatProfile of(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        WeaponCombatProfile profile = BY_ITEM.get(stack.getItem());
        if (profile != null) {
            return profile;
        }
        for (Map.Entry<TagKey<Item>, WeaponCombatProfile> entry : BY_TAG.entrySet()) {
            if (stack.is(entry.getKey())) {
                return entry.getValue();
            }
        }
        WeaponType type = familyOf(stack);
        return type == null ? null : WeaponCombatProfile.defaults(type);
    }

    @Nullable
    private static WeaponType familyOf(ItemStack stack) {
        if (stack.is(DAGGERS)) {
            return WeaponType.DAGGER;
        }
        if (stack.is(HALBERDS)) {
            return WeaponType.HALBERD;
        }
        if (stack.is(MACES) || stack.getItem() instanceof MaceItem) {
            return WeaponType.MACE;
        }
        if (stack.is(SPEARS) || stack.getItem() instanceof TridentItem) {
            return WeaponType.TRIDENT;
        }
        if (stack.is(ItemTags.SWORDS)) {
            return WeaponType.SWORD;
        }
        if (stack.is(ItemTags.AXES)) {
            return WeaponType.AXE;
        }
        return null;
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> entries, ResourceManager manager, ProfilerFiller profiler) {
        BY_ITEM.clear();
        BY_TAG.clear();
        for (Map.Entry<ResourceLocation, JsonElement> entry : entries.entrySet()) {
            try {
                JsonObject json = GsonHelper.convertToJsonObject(entry.getValue(), "combat profile");
                WeaponType type = WeaponType.byName(GsonHelper.getAsString(json, "type"));
                if (type == null) {
                    throw new IllegalArgumentException("unknown type " + GsonHelper.getAsString(json, "type"));
                }
                WeaponCombatProfile base = WeaponCombatProfile.defaults(type);
                AttackType slashType = json.has("slash_type") ? AttackType.valueOf(GsonHelper.getAsString(json, "slash_type").toUpperCase(java.util.Locale.ROOT)) : base.slashType();
                WeaponCombatProfile profile = new WeaponCombatProfile(type,
                        GsonHelper.getAsFloat(json, "blade_length", base.bladeLength()),
                        GsonHelper.getAsFloat(json, "arc", base.arc()),
                        GsonHelper.getAsFloat(json, "windup_scale", base.windupScale()),
                        GsonHelper.getAsFloat(json, "active_scale", base.activeScale()),
                        GsonHelper.getAsFloat(json, "recovery_scale", base.recoveryScale()),
                        GsonHelper.getAsFloat(json, "damage_scale", base.damageScale()),
                        GsonHelper.getAsFloat(json, "force", base.force()),
                        GsonHelper.getAsBoolean(json, "can_slash", base.canSlash()),
                        GsonHelper.getAsBoolean(json, "can_stab", base.canStab()),
                        slashType);
                for (JsonElement item : GsonHelper.getAsJsonArray(json, "items", new com.google.gson.JsonArray())) {
                    ResourceLocation id = ResourceLocation.parse(item.getAsString());
                    BuiltInRegistries.ITEM.getOptional(id).ifPresent(i -> BY_ITEM.put(i, profile));
                }
                for (JsonElement tag : GsonHelper.getAsJsonArray(json, "tags", new com.google.gson.JsonArray())) {
                    BY_TAG.put(TagKey.create(Registries.ITEM, ResourceLocation.parse(tag.getAsString())), profile);
                }
            } catch (RuntimeException e) {
                RealisticDismemberment.LOGGER.error("Bad combat profile {}: {}", entry.getKey(), e.getMessage());
            }
        }
        RealisticDismemberment.LOGGER.info("Loaded {} item and {} tag combat profiles", BY_ITEM.size(), BY_TAG.size());
    }
}
