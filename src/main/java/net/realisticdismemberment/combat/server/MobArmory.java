package net.realisticdismemberment.combat.server;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.Stance;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Arms mobs when they first appear in the world (natural spawns, spawners, eggs, commands — not when loaded from disk):
 * some zombies get a melee weapon, some skeletons a sword or an axe instead of the bow (their vanilla AI then switches
 * to melee by itself), and armed mobs may take a stance.
 */
public final class MobArmory {
    // mostly poor weapons: an armed zombie should be a threat to read and parry, not a one-shot
    private static final Item[] ZOMBIE_WEAPONS = {Items.WOODEN_SWORD, Items.WOODEN_SWORD, Items.STONE_SWORD, Items.STONE_SWORD, Items.STONE_SWORD,
            Items.GOLDEN_SWORD, Items.GOLDEN_SWORD, Items.WOODEN_AXE, Items.IRON_SWORD};
    private static final Item[] SKELETON_WEAPONS = {Items.STONE_SWORD, Items.STONE_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.WOODEN_AXE};

    private MobArmory() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob) || !DismembermentConfig.active()) {
            return;
        }
        if (DismembermentConfig.MOB_SPAWN_WEAPONS.get() && MobAttackController.eligibleType(mob)) {
            arm(mob, mob.getRandom());
        }
        if (WeaponProfileRegistry.of(mob.getMainHandItem()) != null && MobAttackController.eligible(mob)
                && mob.getRandom().nextFloat() < DismembermentConfig.MOB_STANCE_CHANCE.get()) {
            Guard.setStance(mob, mob.getRandom().nextFloat() < 0.6F ? Stance.OFFENSIVE : Stance.DEFENSIVE);
        }
    }

    /** Gives the mob a weapon by the chances of its kind (public for tests). */
    public static boolean arm(Mob mob, RandomSource random) {
        EntityType<?> type = mob.getType();
        ItemStack held = mob.getMainHandItem();
        if ((type == EntityType.ZOMBIE || type == EntityType.HUSK || type == EntityType.ZOMBIE_VILLAGER) && held.isEmpty()
                && random.nextFloat() < DismembermentConfig.ZOMBIE_WEAPON_CHANCE.get()) {
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ZOMBIE_WEAPONS[random.nextInt(ZOMBIE_WEAPONS.length)]));
            return true;
        }
        if (mob instanceof AbstractSkeleton skeleton && type != EntityType.WITHER_SKELETON && held.is(Items.BOW)
                && random.nextFloat() < DismembermentConfig.SKELETON_MELEE_CHANCE.get()) {
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(SKELETON_WEAPONS[random.nextInt(SKELETON_WEAPONS.length)]));
            skeleton.reassessWeaponGoal(); // vanilla: no bow in hand, so the melee goal takes over
            return true;
        }
        return false;
    }
}
