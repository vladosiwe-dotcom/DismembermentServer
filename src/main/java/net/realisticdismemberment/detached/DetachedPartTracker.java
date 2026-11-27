package net.realisticdismemberment.detached;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Enforces the configurable maximum of simultaneous detached parts per dimension; the oldest pieces are removed
 * first so heavy fights cannot flood the world with entities.
 */
public final class DetachedPartTracker {
    private static final Map<ServerLevel, Deque<DetachedPartEntity>> PARTS = new WeakHashMap<>();

    private DetachedPartTracker() {}

    public static void register(ServerLevel level, DetachedPartEntity part) {
        Deque<DetachedPartEntity> deque = PARTS.computeIfAbsent(level, l -> new ArrayDeque<>());
        deque.removeIf(Entity::isRemoved);
        deque.addLast(part);
        int max = DismembermentConfig.MAX_DETACHED_PARTS.get();
        while (deque.size() > max) {
            DetachedPartEntity oldest = deque.pollFirst();
            if (oldest != null && !oldest.isRemoved()) {
                oldest.discard();
            }
        }
    }

    public static int count(ServerLevel level) {
        Deque<DetachedPartEntity> deque = PARTS.get(level);
        if (deque == null) {
            return 0;
        }
        deque.removeIf(Entity::isRemoved);
        return deque.size();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            PARTS.remove(level);
        }
    }
}
