package net.realisticdismemberment.weapon;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.WeaponClassifier;
import org.jetbrains.annotations.Nullable;

/**
 * Central weapon data: base stats per weapon family, modified by material, Sharpness and wear. Data packs add or
 * override base stats ({@code data/<ns>/realisticdismemberment/weapons/<name>.json}):
 * <pre>{ "items": ["minecraft:iron_axe", "#minecraft:axes"], "type": "slash", "cutting_efficiency": 1.3 }</pre>
 */
public final class WeaponStatsRegistry {
    private static volatile Map<Item, WeaponStats> itemOverrides = Map.of();
    private static volatile Map<TagKey<Item>, WeaponStats> tagOverrides = Map.of();

    private WeaponStatsRegistry() {}

    /** Effective stats of a melee weapon at the moment of the blow. */
    public static WeaponStats melee(ItemStack stack, @Nullable Level level) {
        if (stack.isEmpty()) {
            return WeaponStats.BARE_HAND;
        }
        WeaponStats base = base(stack);
        float efficiency = base.cuttingEfficiency() * material(stack) * sharpness(stack, level) * wear(stack)
                * DismembermentConfig.CUTTING_EFFICIENCY_MULTIPLIER.get().floatValue();
        return base.withEfficiency(Mth.clamp(efficiency, 0.0F, 3.0F));
    }

    /** Effective stats of a projectile entity (arrows, bolts, tridents). */
    public static WeaponStats projectile(Entity projectile, @Nullable Level level) {
        float multiplier = DismembermentConfig.CUTTING_EFFICIENCY_MULTIPLIER.get().floatValue();
        if (projectile instanceof ThrownTrident trident) {
            ItemStack weapon = trident.getWeaponItem() != null ? trident.getWeaponItem() : new ItemStack(Items.TRIDENT);
            return new WeaponStats(AttackType.PIERCE, Mth.clamp(0.8F * wear(weapon) * multiplier, 0.0F, 3.0F), true);
        }
        if (projectile instanceof AbstractArrow arrow) {
            // a crossbow bolt is heavier and faster than a bow arrow; a spectral arrow has a blunter glowstone tip
            float base = arrow.shotFromCrossbow() ? 0.55F : projectile instanceof SpectralArrow ? 0.35F : 0.4F;
            return new WeaponStats(AttackType.PIERCE, Mth.clamp(base * multiplier, 0.0F, 3.0F), true);
        }
        return WeaponStats.UNKNOWN;
    }

    /** Base stats of the weapon family (data packs first). */
    public static WeaponStats base(ItemStack stack) {
        WeaponStats override = itemOverrides.get(stack.getItem());
        if (override != null) {
            return override;
        }
        for (Map.Entry<TagKey<Item>, WeaponStats> entry : tagOverrides.entrySet()) {
            if (stack.is(entry.getKey())) {
                return entry.getValue();
            }
        }
        if (stack.is(ItemTags.AXES)) {
            return new WeaponStats(AttackType.SLASH, 1.3F, true); // heavy edge, made for chopping
        }
        if (stack.is(ItemTags.SWORDS)) {
            return new WeaponStats(AttackType.SLASH, 1.0F, true);
        }
        if (stack.is(ItemTags.HOES)) {
            return new WeaponStats(AttackType.SLASH, 0.55F, true);
        }
        if (stack.is(Items.SHEARS)) {
            return new WeaponStats(AttackType.SLASH, 0.35F, true);
        }
        if (stack.getItem() instanceof TridentItem) {
            return new WeaponStats(AttackType.PIERCE, 0.45F, true);
        }
        if (stack.is(ItemTags.PICKAXES)) {
            return new WeaponStats(AttackType.PIERCE, 0.25F, true);
        }
        if (stack.getItem() instanceof MaceItem || stack.is(ItemTags.SHOVELS)) {
            return new WeaponStats(AttackType.BLUNT, 0.0F, true);
        }
        // data-pack tags of the mod itself (slashing/piercing/blunt) without explicit efficiency
        AttackType tagged = WeaponClassifier.classifyTagsOnly(stack);
        if (tagged != null) {
            return new WeaponStats(tagged, tagged == AttackType.SLASH ? 0.9F : tagged == AttackType.PIERCE ? 0.4F : 0.0F, true);
        }
        return WeaponStats.UNKNOWN;
    }

    /** Better materials hold a better edge. */
    public static float material(ItemStack stack) {
        if (!(stack.getItem() instanceof TieredItem tiered)) {
            return 1.0F;
        }
        Tier tier = tiered.getTier();
        if (tier instanceof Tiers vanilla) {
            return switch (vanilla) {
                case WOOD -> 0.55F;
                case STONE -> 0.7F;
                case GOLD -> 0.65F;
                case IRON -> 0.85F;
                case DIAMOND -> 1.0F;
                case NETHERITE -> 1.15F;
            };
        }
        // modded tiers: judge by their damage bonus (wood 0 .. netherite 4)
        return Mth.clamp(0.6F + tier.getAttackDamageBonus() * 0.13F, 0.5F, 1.3F);
    }

    /** Sharpness improves the edge: +8% per level. */
    public static float sharpness(ItemStack stack, @Nullable Level level) {
        if (level == null) {
            return 1.0F;
        }
        Holder<Enchantment> sharpness = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.SHARPNESS).orElse(null);
        if (sharpness == null) {
            return 1.0F;
        }
        int lvl = EnchantmentHelper.getItemEnchantmentLevel(sharpness, stack);
        return 1.0F + 0.08F * Mth.clamp(lvl, 0, 10);
    }

    /** A worn weapon cuts worse: down to 65% just before it breaks. */
    public static float wear(ItemStack stack) {
        if (!stack.isDamageableItem() || stack.getMaxDamage() <= 0) {
            return 1.0F;
        }
        float worn = Mth.clamp(stack.getDamageValue() / (float) stack.getMaxDamage(), 0.0F, 1.0F);
        return 1.0F - 0.35F * worn * worn;
    }

    // ------------------------------------------------------------------ data packs

    private record DataFile(List<String> items, AttackType type, float cuttingEfficiency) {
        static final Codec<DataFile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.listOf().fieldOf("items").forGetter(DataFile::items),
                AttackType.CODEC.fieldOf("type").forGetter(DataFile::type),
                Codec.floatRange(0.0F, 3.0F).fieldOf("cutting_efficiency").forGetter(DataFile::cuttingEfficiency)
        ).apply(i, DataFile::new));
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new SimpleJsonResourceReloadListener(new com.google.gson.Gson(), "realisticdismemberment/weapons") {
            @Override
            protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
                Map<Item, WeaponStats> items = new HashMap<>();
                Map<TagKey<Item>, WeaponStats> tags = new HashMap<>();
                files.forEach((id, json) -> DataFile.CODEC.parse(JsonOps.INSTANCE, json)
                        .resultOrPartial(error -> RealisticDismemberment.LOGGER.error("Invalid weapon stats {}: {}", id, error))
                        .ifPresent(file -> {
                            WeaponStats stats = new WeaponStats(file.type(), file.cuttingEfficiency(), true);
                            for (String entry : file.items()) {
                                if (entry.startsWith("#")) {
                                    ResourceLocation tag = ResourceLocation.tryParse(entry.substring(1));
                                    if (tag != null) {
                                        tags.put(TagKey.create(Registries.ITEM, tag), stats);
                                    }
                                } else {
                                    ResourceLocation item = ResourceLocation.tryParse(entry);
                                    if (item != null && BuiltInRegistries.ITEM.containsKey(item)) {
                                        items.put(BuiltInRegistries.ITEM.get(item), stats);
                                    } else {
                                        RealisticDismemberment.LOGGER.warn("Weapon stats {} name unknown item {}", id, entry);
                                    }
                                }
                            }
                        }));
                itemOverrides = Map.copyOf(items);
                tagOverrides = Map.copyOf(tags);
                RealisticDismemberment.LOGGER.info("Loaded weapon stats for {} items and {} tags from data packs", items.size(), tags.size());
            }
        });
    }
}
