package net.realisticdismemberment.client.render;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.BloodType;
import net.realisticdismemberment.adapter.CreatureAdapter;

/**
 * Cut caps and wound overlays per tissue type ({@link BloodType}): {@code textures/entity/tissue/cap_<type>.png} and
 * {@code wounds_<type>.png}. A missing file (e.g. removed by a resource pack) falls back to the generic
 * {@code flesh.png} / {@code wounds.png}. Lookups are cached and cleared on resource reload.
 */
public final class TissueTextures {
    private static final Map<BloodType, ResourceLocation> CAPS = new EnumMap<>(BloodType.class);
    private static final Map<BloodType, ResourceLocation> WOUNDS = new EnumMap<>(BloodType.class);

    private TissueTextures() {}

    public static ResourceLocation cap(BloodType type) {
        return CAPS.computeIfAbsent(type, t -> existing("cap_", t, LivingBodyRenderer.FLESH));
    }

    public static ResourceLocation wounds(BloodType type) {
        return WOUNDS.computeIfAbsent(type, t -> existing("wounds_", t, LivingBodyRenderer.WOUNDS));
    }

    public static BloodType of(LivingEntity entity) {
        CreatureAdapter adapter = AdapterRegistry.find(entity);
        return adapter == null ? BloodType.RED : adapter.bloodType(entity);
    }

    public static void clear() {
        CAPS.clear();
        WOUNDS.clear();
    }

    private static ResourceLocation existing(String prefix, BloodType type, ResourceLocation fallback) {
        ResourceLocation id = RealisticDismemberment.id("textures/entity/tissue/" + prefix + type.name().toLowerCase(java.util.Locale.ROOT) + ".png");
        return Minecraft.getInstance().getResourceManager().getResource(id).isPresent() ? id : fallback;
    }
}
