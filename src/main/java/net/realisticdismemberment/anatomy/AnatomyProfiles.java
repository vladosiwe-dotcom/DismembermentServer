package net.realisticdismemberment.anatomy;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.hit.AttackType;
import org.jetbrains.annotations.Nullable;

/**
 * Built-in anatomy profiles plus profiles from data packs.
 * <p>
 * Data pack format ({@code data/<ns>/realisticdismemberment/anatomy/<name>.json}):
 * <pre>{
 *   "entities": ["minecraft:zombie", "#minecraft:skeletons"],   // optional: creatures that use this profile
 *   "reference_health": 20,
 *   "head_loss_fatal": true,
 *   "parts": { "head": { "max_health": 14, "resistance": 0.1, "vulnerability": {"blunt": 1.3},
 *                        "critical_threshold": 0.2, "severable": false, "sever_resistance": 1.0,
 *                        "penetration_resistance": 2.2 }, ... }
 * }</pre>
 * A file whose id equals a built-in profile id replaces that profile. Creatures listed in {@code entities} use the
 * profile instead of their adapter's default (the adapter still decides the body layout and whether it is supported).
 */
public final class AnatomyProfiles {
    public static final ResourceLocation HUMANOID = RealisticDismemberment.id("humanoid");
    public static final ResourceLocation UNDEAD = RealisticDismemberment.id("undead");
    public static final ResourceLocation SKELETAL = RealisticDismemberment.id("skeletal");
    public static final ResourceLocation FALLBACK = RealisticDismemberment.id("fallback");

    private static final Map<ResourceLocation, AnatomyProfile> BUILTIN = new ConcurrentHashMap<>();
    private static volatile Map<ResourceLocation, AnatomyProfile> fromData = Map.of();
    private static volatile Map<EntityType<?>, ResourceLocation> byType = Map.of();
    private static volatile Map<TagKey<EntityType<?>>, ResourceLocation> byTag = Map.of();

    static {
        // reference health 20 (a zombie, a player); parts scale with the real creature
        registerBuiltin(AnatomyProfile.builder(HUMANOID, 20.0F)
                .part(BodyPart.HEAD, PartStats.builder(20).critical(0.2F).notSeverable().penetration(2.2F)
                        .vulnerable(AttackType.BLUNT, 1.2F).vulnerable(AttackType.SLASH, 0.9F).build())
                .part(BodyPart.NECK, PartStats.builder(10).critical(0.25F).penetration(1.0F).build())
                .part(BodyPart.TORSO, PartStats.builder(36).resistance(0.1F).critical(0.1F).notSeverable().penetration(4.0F).build())
                .pair(BodyPart.RIGHT_ARM, PartStats.builder(12).penetration(0.9F).build())
                .pair(BodyPart.RIGHT_FOREARM, PartStats.builder(10).penetration(0.7F).build())
                .pair(BodyPart.RIGHT_THIGH, PartStats.builder(14).severResistance(1.2F).penetration(1.3F).build())
                .pair(BodyPart.RIGHT_LEG, PartStats.builder(12).penetration(1.0F).build())
                .build());
        // rotten flesh tears easily, but the undead feel no pain: slightly tougher torso
        registerBuiltin(AnatomyProfile.builder(UNDEAD, 20.0F)
                .part(BodyPart.HEAD, PartStats.builder(20).critical(0.2F).notSeverable().penetration(2.0F)
                        .vulnerable(AttackType.BLUNT, 1.2F).vulnerable(AttackType.SLASH, 0.9F).build())
                .part(BodyPart.NECK, PartStats.builder(9).critical(0.25F).severResistance(0.8F).penetration(0.9F).build())
                .part(BodyPart.TORSO, PartStats.builder(34).resistance(0.15F).critical(0.1F).notSeverable().penetration(3.5F).build())
                .pair(BodyPart.RIGHT_ARM, PartStats.builder(11).severResistance(0.8F).vulnerable(AttackType.SLASH, 1.15F).penetration(0.8F).build())
                .pair(BodyPart.RIGHT_FOREARM, PartStats.builder(9).severResistance(0.8F).vulnerable(AttackType.SLASH, 1.15F).penetration(0.6F).build())
                .pair(BodyPart.RIGHT_THIGH, PartStats.builder(13).penetration(1.2F).build())
                .pair(BodyPart.RIGHT_LEG, PartStats.builder(11).severResistance(0.9F).penetration(0.9F).build())
                .build());
        // bare bones: blades and points glance off, blunt force shatters, arrows pass between the bones
        registerBuiltin(AnatomyProfile.builder(SKELETAL, 20.0F)
                .part(BodyPart.HEAD, PartStats.builder(16).critical(0.2F).notSeverable().penetration(1.5F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.SLASH, 0.75F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .part(BodyPart.NECK, PartStats.builder(6).critical(0.3F).severResistance(0.7F).penetration(0.3F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .part(BodyPart.TORSO, PartStats.builder(24).critical(0.1F).notSeverable().penetration(0.4F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.SLASH, 0.75F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .pair(BodyPart.RIGHT_ARM, PartStats.builder(8).severResistance(0.7F).penetration(0.3F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.SLASH, 0.75F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .pair(BodyPart.RIGHT_FOREARM, PartStats.builder(7).severResistance(0.7F).penetration(0.3F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.SLASH, 0.75F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .pair(BodyPart.RIGHT_THIGH, PartStats.builder(10).severResistance(0.7F).penetration(0.3F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.SLASH, 0.75F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .pair(BodyPart.RIGHT_LEG, PartStats.builder(9).severResistance(0.7F).penetration(0.3F)
                        .vulnerable(AttackType.BLUNT, 1.6F).vulnerable(AttackType.SLASH, 0.75F).vulnerable(AttackType.PIERCE, 0.4F).build())
                .build());
        // unknown creatures: zones only (never severed, see FallbackAdapter), generous health so nothing breaks early
        registerBuiltin(AnatomyProfile.builder(FALLBACK, 20.0F)
                .part(BodyPart.HEAD, PartStats.builder(16).notSeverable().build())
                .part(BodyPart.TORSO, PartStats.builder(40).notSeverable().build())
                .pair(BodyPart.RIGHT_LEG, PartStats.builder(16).notSeverable().build())
                .headLossNotFatal()
                .build());
    }

    private AnatomyProfiles() {}

    public static void registerBuiltin(AnatomyProfile profile) {
        BUILTIN.put(profile.id(), profile);
    }

    public static AnatomyProfile get(ResourceLocation id) {
        AnatomyProfile profile = fromData.get(id);
        if (profile == null) {
            profile = BUILTIN.get(id);
        }
        return profile != null ? profile : BUILTIN.get(HUMANOID);
    }

    /** Data-pack profile assigned to this creature type, if any. */
    @Nullable
    public static ResourceLocation overrideFor(LivingEntity entity) {
        ResourceLocation id = byType.get(entity.getType());
        if (id != null) {
            return id;
        }
        for (Map.Entry<TagKey<EntityType<?>>, ResourceLocation> entry : byTag.entrySet()) {
            if (entity.getType().is(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ data packs

    private record DataFile(List<String> entities, AnatomyProfile profile) {
        static final Codec<DataFile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.listOf().optionalFieldOf("entities", List.of()).forGetter(DataFile::entities),
                AnatomyProfile.BODY_CODEC.fieldOf("profile").forGetter(DataFile::profile)
        ).apply(i, DataFile::new));
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    private static final class Loader extends SimpleJsonResourceReloadListener {
        Loader() {
            super(new com.google.gson.Gson(), "realisticdismemberment/anatomy");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
            Map<ResourceLocation, AnatomyProfile> profiles = new HashMap<>();
            Map<EntityType<?>, ResourceLocation> types = new HashMap<>();
            Map<TagKey<EntityType<?>>, ResourceLocation> tags = new HashMap<>();
            files.forEach((id, json) -> {
                // the file body is the profile itself plus an optional "entities" list
                com.google.gson.JsonObject wrapped = new com.google.gson.JsonObject();
                if (json.isJsonObject() && json.getAsJsonObject().has("entities")) {
                    wrapped.add("entities", json.getAsJsonObject().get("entities"));
                }
                wrapped.add("profile", json);
                DataFile.CODEC.parse(JsonOps.INSTANCE, wrapped)
                        .resultOrPartial(error -> RealisticDismemberment.LOGGER.error("Invalid anatomy profile {}: {}", id, error))
                        .ifPresent(file -> {
                            profiles.put(id, file.profile().withId(id));
                            for (String entity : file.entities()) {
                                if (entity.startsWith("#")) {
                                    ResourceLocation tag = ResourceLocation.tryParse(entity.substring(1));
                                    if (tag != null) {
                                        tags.put(TagKey.create(Registries.ENTITY_TYPE, tag), id);
                                    }
                                } else {
                                    ResourceLocation typeId = ResourceLocation.tryParse(entity);
                                    if (typeId != null && BuiltInRegistries.ENTITY_TYPE.containsKey(typeId)) {
                                        types.put(BuiltInRegistries.ENTITY_TYPE.get(typeId), id);
                                    } else {
                                        RealisticDismemberment.LOGGER.warn("Anatomy profile {} names unknown entity {}", id, entity);
                                    }
                                }
                            }
                        });
            });
            fromData = Map.copyOf(profiles);
            byType = Map.copyOf(types);
            byTag = Map.copyOf(tags);
            RealisticDismemberment.LOGGER.info("Loaded {} anatomy profiles from data packs", profiles.size());
        }
    }
}
