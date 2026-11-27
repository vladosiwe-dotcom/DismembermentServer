package net.realisticdismemberment.client.render;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.detached.DetachedPartEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the model and texture a detached part should be drawn with: the renderer registered for the creature
 * it came from (so modded textures and resource packs apply), or the owning player's skin.
 */
public final class SourceModels {
    public record Source(EntityModel<?> model, ResourceLocation texture) {}

    private static final Map<EntityType<?>, Optional<LivingEntity>> DUMMIES = new HashMap<>();

    private SourceModels() {}

    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Source resolve(DetachedPartEntity part) {
        Minecraft mc = Minecraft.getInstance();
        if (part.sourceUuid().isPresent()) {
            return player(part.sourceUuid().get());
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(part.sourceType());
        // prefer the real creature while it is still around (its own texture variant)
        Entity source = part.level().getEntity(part.sourceEntityId());
        LivingEntity reference = source instanceof LivingEntity living && living.getType() == type ? living : dummy(type, part.level());
        if (reference == null) {
            return null;
        }
        EntityRenderer<?> renderer = mc.getEntityRenderDispatcher().renderers.get(type);
        if (!(renderer instanceof LivingEntityRenderer living)) {
            return null;
        }
        return new Source(living.getModel(), ((EntityRenderer) living).getTextureLocation(reference));
    }

    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Source player(UUID uuid) {
        Minecraft mc = Minecraft.getInstance();
        PlayerSkin skin = DefaultPlayerSkin.get(uuid);
        if (mc.getConnection() != null) {
            PlayerInfo info = mc.getConnection().getPlayerInfo(uuid);
            if (info != null) {
                skin = info.getSkin();
            }
        }
        EntityRenderer<?> renderer = mc.getEntityRenderDispatcher().getSkinMap().get(skin.model());
        if (!(renderer instanceof LivingEntityRenderer living)) {
            return null;
        }
        return new Source(living.getModel(), skin.texture());
    }

    @Nullable
    private static LivingEntity dummy(EntityType<?> type, net.minecraft.world.level.Level level) {
        if (!(level instanceof ClientLevel)) {
            return null;
        }
        return DUMMIES.computeIfAbsent(type, t -> {
            Entity created = t.create(level);
            return created instanceof LivingEntity living ? Optional.of(living) : Optional.empty();
        }).orElse(null);
    }

    /** Dummies hold a level reference; drop them when the world changes. */
    public static void clear() {
        DUMMIES.clear();
    }
}
