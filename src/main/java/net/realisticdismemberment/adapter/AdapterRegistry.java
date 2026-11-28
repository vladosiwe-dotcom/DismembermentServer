package net.realisticdismemberment.adapter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.config.DismembermentConfig;
import org.jetbrains.annotations.Nullable;

/**
 * Ordered list of {@link CreatureAdapter}s. Creatures are only dismembered when an adapter explicitly
 * claims them; everything else gets the {@link FallbackAdapter} (or nothing).
 */
public final class AdapterRegistry {
    /** Entity types in this tag are never handled, whatever adapter would match. */
    public static final TagKey<EntityType<?>> BLACKLIST = TagKey.create(Registries.ENTITY_TYPE, RealisticDismemberment.id("blacklist"));
    /** Biped entity types from other mods that should use the generic humanoid adapter. */
    public static final TagKey<EntityType<?>> EXTRA_HUMANOIDS = TagKey.create(Registries.ENTITY_TYPE, RealisticDismemberment.id("humanoids"));

    public static final ResourceLocation PLAYER = RealisticDismemberment.id("player");
    public static final ResourceLocation ZOMBIE = RealisticDismemberment.id("zombie");
    public static final ResourceLocation SKELETON = RealisticDismemberment.id("skeleton");
    public static final ResourceLocation PIGLIN = RealisticDismemberment.id("piglin");
    public static final ResourceLocation ILLAGER = RealisticDismemberment.id("illager");
    public static final ResourceLocation VILLAGER = RealisticDismemberment.id("villager");
    public static final ResourceLocation WITCH = RealisticDismemberment.id("witch");
    public static final ResourceLocation TAGGED_HUMANOID = RealisticDismemberment.id("tagged_humanoid");

    private static final List<CreatureAdapter> ADAPTERS = new CopyOnWriteArrayList<>();
    private static final FallbackAdapter FALLBACK = new FallbackAdapter();

    private AdapterRegistry() {}

    public static void register(CreatureAdapter adapter) {
        ADAPTERS.removeIf(existing -> existing.id().equals(adapter.id()));
        List<CreatureAdapter> sorted = new ArrayList<>(ADAPTERS);
        sorted.add(adapter);
        sorted.sort(Comparator.comparingInt(CreatureAdapter::priority).reversed());
        ADAPTERS.clear();
        ADAPTERS.addAll(sorted);
    }

    public static List<CreatureAdapter> all() {
        return List.copyOf(ADAPTERS);
    }

    @Nullable
    public static CreatureAdapter byId(ResourceLocation id) {
        for (CreatureAdapter adapter : ADAPTERS) {
            if (adapter.id().equals(id)) {
                return adapter;
            }
        }
        return FALLBACK.id().equals(id) ? FALLBACK : null;
    }

    /** The adapter that handles this creature, the fallback, or {@code null} when it must be left alone. */
    @Nullable
    public static CreatureAdapter find(LivingEntity entity) {
        if (entity.getType().is(BLACKLIST) || isConfigBlacklisted(entity.getType())) {
            return null;
        }
        if (entity instanceof Player && !DismembermentConfig.PLAYER_LIMB_DAMAGE.get()) {
            return null;
        }
        for (CreatureAdapter adapter : ADAPTERS) {
            if (adapter.matches(entity)) {
                return adapter;
            }
        }
        return FALLBACK.matches(entity) ? FALLBACK : null;
    }

    private static boolean isConfigBlacklisted(EntityType<?> type) {
        List<? extends String> list = DismembermentConfig.ENTITY_BLACKLIST.get();
        if (list.isEmpty()) {
            return false;
        }
        String key = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        return list.contains(key);
    }

    public static void registerBuiltins() {
        register(HumanoidAdapter.builder(PLAYER, e -> e instanceof Player)
                .priority(100)
                .build());
        register(HumanoidAdapter.builder(ZOMBIE, e -> e instanceof Zombie)
                .priority(80)
                .layout(BodyLayout.BIPED_ARMS_FORWARD)
                .profile(net.realisticdismemberment.anatomy.AnatomyProfiles.UNDEAD)
                .enabledWhen(DismembermentConfig.SUPPORT_ZOMBIES::get)
                .blood(e -> e instanceof Drowned ? BloodType.MURKY : e instanceof Husk ? BloodType.ROTTEN : BloodType.ROTTEN)
                .attacksWithoutArms()
                .build());
        register(HumanoidAdapter.builder(SKELETON, e -> e instanceof AbstractSkeleton)
                .priority(80)
                .profile(net.realisticdismemberment.anatomy.AnatomyProfiles.SKELETAL)
                .enabledWhen(DismembermentConfig.SUPPORT_SKELETONS::get)
                .blood(e -> e instanceof WitherSkeleton ? BloodType.ASH : e instanceof Stray ? BloodType.BONE : BloodType.BONE)
                .build());
        register(HumanoidAdapter.builder(PIGLIN, e -> e instanceof AbstractPiglin)
                .priority(70)
                .enabledWhen(DismembermentConfig.SUPPORT_PIGLINS::get)
                .build());
        register(HumanoidAdapter.builder(ILLAGER, e -> e instanceof AbstractIllager)
                .priority(70)
                .layout(BodyLayout.VILLAGER)
                .enabledWhen(DismembermentConfig.SUPPORT_ILLAGERS::get)
                .build());
        register(HumanoidAdapter.builder(WITCH, e -> e instanceof Witch)
                .priority(70)
                .layout(BodyLayout.VILLAGER)
                .enabledWhen(DismembermentConfig.SUPPORT_WITCHES::get)
                .build());
        register(HumanoidAdapter.builder(VILLAGER, e -> e instanceof AbstractVillager)
                .priority(60)
                .layout(BodyLayout.VILLAGER)
                .enabledWhen(DismembermentConfig.SUPPORT_VILLAGERS::get)
                .build());
        register(HumanoidAdapter.builder(TAGGED_HUMANOID, e -> e.getType().is(EXTRA_HUMANOIDS))
                .priority(10)
                .build());
    }
}
