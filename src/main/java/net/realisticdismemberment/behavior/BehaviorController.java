package net.realisticdismemberment.behavior;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.core.DamageProcessor;

/**
 * EntityBehavior: turns body-part conditions into gameplay. Movement speed and jumping follow the legs,
 * weapons follow the hands, creatures without legs crawl, and players cannot use hands they no longer have.
 */
public final class BehaviorController {
    public static final ResourceLocation SPEED_MODIFIER = RealisticDismemberment.id("limb_speed");
    public static final ResourceLocation JUMP_MODIFIER = RealisticDismemberment.id("limb_jump");

    private BehaviorController() {}

    // ---------------------------------------------------------------- state queries

    /** Lying on the ground: crawling or knocked down (see {@link CombatStates}). */
    public static boolean isProne(LivingEntity entity) {
        return CombatStates.isProne(entity);
    }

    /** Knocks the entity down for a while (delegates to the combat-state system). */
    public static void knockDown(LivingEntity entity, int ticks) {
        CombatStates.knockDown(entity, ticks);
    }

    /**
     * Factor applied to damage dealt by an attacker given its own injuries: 0 cancels the attack entirely.
     */
    public static float attackDamageFactor(DamageSource source) {
        if (!(source.getDirectEntity() instanceof LivingEntity attacker) || source.getDirectEntity() != source.getEntity()) {
            return 1.0F;
        }
        if (CombatStates.preventsAttack(attacker)) {
            return 0.0F; // staggered or lying on the ground
        }
        BodyState state = BodyStates.peek(attacker);
        if (state == null || state.isPristine()) {
            return 1.0F;
        }
        float critical = CombatStates.has(attacker, CombatState.CRITICAL_INJURY) ? 0.75F : 1.0F;
        CreatureAdapter adapter = AdapterRegistry.find(attacker);
        if (adapter == null || !adapter.supportsDismemberment()) {
            return 1.0F;
        }
        BodyPart.Side mainSide = attacker.getMainArm() == HumanoidArm.LEFT ? BodyPart.Side.LEFT : BodyPart.Side.RIGHT;
        BodyPart.Side offSide = mainSide == BodyPart.Side.LEFT ? BodyPart.Side.RIGHT : BodyPart.Side.LEFT;
        boolean main = LimbFunction.handUsable(state, mainSide);
        boolean off = LimbFunction.handUsable(state, offSide);
        if (!main && !off) {
            return adapter.canAttackWithoutArms() ? DismembermentConfig.ARMLESS_DAMAGE.get().floatValue() * critical : 0.0F;
        }
        if (!main) {
            return 0.6F * critical; // fighting with the weak hand
        }
        if (LimbFunction.armWounded(state, mainSide)) {
            return DismembermentConfig.WOUNDED_ARM_DAMAGE.get().floatValue() * critical;
        }
        return critical;
    }

    // ---------------------------------------------------------------- applying state

    /** Re-derives every behaviour modifier from the body state. Call after any functional change. */
    public static void refresh(LivingEntity entity, CreatureAdapter adapter, BodyState state) {
        if (!DismembermentConfig.BEHAVIOUR_CHANGES.get() || !adapter.supportsDismemberment()) {
            clearModifiers(entity);
            return;
        }
        float right = LimbFunction.legEfficiency(state, BodyPart.Side.RIGHT, DismembermentConfig.WOUNDED_LEG_SPEED.get().floatValue());
        float left = LimbFunction.legEfficiency(state, BodyPart.Side.LEFT, DismembermentConfig.WOUNDED_LEG_SPEED.get().floatValue());
        float speed;
        float jump;
        if (right > 0.0F && left > 0.0F) {
            speed = (right + left) * 0.5F;
            jump = speed;
        } else if (right > 0.0F || left > 0.0F) {
            speed = DismembermentConfig.ONE_LEG_SPEED.get().floatValue() * Math.max(right, left);
            jump = 0.5F;
        } else {
            // crawling: the creature drags itself with its arms; without arms it cannot move at all
            int arms = (LimbFunction.handUsable(state, BodyPart.Side.LEFT) ? 1 : 0) + (LimbFunction.handUsable(state, BodyPart.Side.RIGHT) ? 1 : 0);
            float armFactor = arms == 2 ? 1.0F : arms == 1 ? 0.6F : 0.0F;
            speed = adapter.canCrawl() ? DismembermentConfig.CRAWL_SPEED.get().floatValue() * armFactor : 0.0F;
            jump = 0.0F;
        }
        setMultiplier(entity.getAttribute(Attributes.MOVEMENT_SPEED), SPEED_MODIFIER, movementFactor(entity, speed));
        setMultiplier(entity.getAttribute(Attributes.JUMP_STRENGTH), JUMP_MODIFIER, jump);

        enforceHands(entity, state);
        if (entity instanceof Mob mob) {
            switchToWorkingHand(mob, state);
        }
        CombatStates.refresh(entity);
    }

    /**
     * Attribute multiplier that changes the real movement speed by {@code factor}. Mob movement uses the speed
     * attribute twice (as the movement input and as its scale), so a mob's speed grows with the square of the
     * attribute: the multiplier must be the square root. Player input is fixed, so for players it is linear.
     */
    public static float movementFactor(LivingEntity entity, float factor) {
        return entity instanceof Player ? factor : (float) Math.sqrt(Math.max(0.0F, factor));
    }

    /** Undoes everything body-part state may have changed on a player (attributes, forced pose). */
    public static void clearPlayer(Player player) {
        clearModifiers(player);
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(net.realisticdismemberment.combat.CombatStates.STAGGER_MODIFIER);
            speed.removeModifier(net.realisticdismemberment.combat.CombatStates.CRITICAL_MODIFIER);
        }
        player.setForcedPose(null);
    }

    private static void clearModifiers(LivingEntity entity) {
        AttributeInstance speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SPEED_MODIFIER);
        }
        AttributeInstance jump = entity.getAttribute(Attributes.JUMP_STRENGTH);
        if (jump != null) {
            jump.removeModifier(JUMP_MODIFIER);
        }
    }

    private static void setMultiplier(AttributeInstance attribute, ResourceLocation id, float factor) {
        if (attribute == null) {
            return;
        }
        if (factor >= 0.999F) {
            attribute.removeModifier(id);
        } else {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(id, factor - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** Sets the lying or standing pose. Used by {@link CombatStates}. */
    public static void applyPose(LivingEntity entity, boolean prone) {
        if (entity instanceof Player player) {
            player.setForcedPose(prone ? Pose.SWIMMING : null);
        } else if (prone && entity.getPose() != Pose.SWIMMING) {
            entity.setPose(Pose.SWIMMING);
            entity.refreshDimensions();
        } else if (!prone && entity.getPose() == Pose.SWIMMING && !entity.isInWater()) {
            entity.setPose(Pose.STANDING);
            entity.refreshDimensions();
        }
    }

    /** A creature cannot keep items in hands it does not have; bows and crossbows need both. */
    private static void enforceHands(LivingEntity entity, BodyState state) {
        boolean rightHand = LimbFunction.handPresent(state, BodyPart.Side.RIGHT);
        boolean leftHand = LimbFunction.handPresent(state, BodyPart.Side.LEFT);
        for (BodyPart.Side side : new BodyPart.Side[]{BodyPart.Side.RIGHT, BodyPart.Side.LEFT}) {
            EquipmentSlot slot = DamageProcessor.handSlot(entity, side);
            ItemStack stack = entity.getItemBySlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            boolean present = side == BodyPart.Side.RIGHT ? rightHand : leftHand;
            boolean twoHanded = stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem;
            boolean usable = LimbFunction.handUsable(state, side);
            if (!present || (twoHanded && !(rightHand && leftHand && usable))) {
                // players keep their inventory; only mobs actually lose the item
                if (!(entity instanceof Player)) {
                    entity.setItemSlot(slot, ItemStack.EMPTY);
                    entity.spawnAtLocation(stack);
                }
            }
        }
    }

    /**
     * A mob that lost its weapon arm becomes left/right handed so that attacks, swing animations and item
     * pickup move to the arm it still has.
     */
    private static void switchToWorkingHand(Mob mob, BodyState state) {
        BodyPart.Side main = mob.getMainArm() == HumanoidArm.LEFT ? BodyPart.Side.LEFT : BodyPart.Side.RIGHT;
        BodyPart.Side off = main == BodyPart.Side.LEFT ? BodyPart.Side.RIGHT : BodyPart.Side.LEFT;
        if (!LimbFunction.handPresent(state, main) && LimbFunction.handPresent(state, off)) {
            ItemStack offItem = mob.getItemBySlot(EquipmentSlot.OFFHAND);
            mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            mob.setLeftHanded(main == BodyPart.Side.RIGHT);
            // what was in the remaining hand is now its main-hand item
            if (!offItem.isEmpty()) {
                mob.setItemSlot(EquipmentSlot.MAINHAND, offItem);
            }
        }
    }

    // ---------------------------------------------------------------- events

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity living) || living.level().isClientSide) {
            return;
        }
        if (living.tickCount % 10 != 0) {
            return;
        }
        BodyState state = BodyStates.peek(living);
        if (state == null || state.isPristine() || !DismembermentConfig.BEHAVIOUR_CHANGES.get()) {
            return;
        }
        if (living instanceof Mob) {
            // mobs pick up and get equipped with items; keep enforcing the missing hands
            enforceHands(living, state);
        }
        boolean prone = isProne(living);
        if (prone != (living.getPose() == Pose.SWIMMING) && !(living instanceof Player)) {
            applyPose(living, prone);
        }
    }

    /** Crawling mobs get a low hitbox, like a crawling player. */
    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player) && event.getPose() == Pose.SWIMMING
                && !living.isInWater() && living.hasData(net.realisticdismemberment.registry.ModRegistries.BODY_STATE.get())) {
            EntityDimensions old = event.getNewSize();
            float height = Math.min(old.height(), old.width() + 0.1F);
            event.setNewSize(EntityDimensions.scalable(old.width(), height).withEyeHeight(height * 0.8F));
        }
    }

    private static boolean playerHandBlocked(Player player, InteractionHand hand) {
        if (!DismembermentConfig.BEHAVIOUR_CHANGES.get()) {
            return false;
        }
        BodyState state = BodyStates.peek(player);
        if (state == null || state.isPristine()) {
            return false;
        }
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        return !LimbFunction.handUsable(state, arm == HumanoidArm.LEFT ? BodyPart.Side.LEFT : BodyPart.Side.RIGHT);
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (playerHandBlocked(event.getEntity(), event.getHand())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (playerHandBlocked(event.getEntity(), event.getHand())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (playerHandBlocked(event.getEntity(), event.getHand())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (playerHandBlocked(event.getEntity(), InteractionHand.MAIN_HAND)) {
            event.setCanceled(true);
        }
    }

}
