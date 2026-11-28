package net.realisticdismemberment.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.registry.ModRegistries;

/** Players are outside the body-part system by default: normal damage, no body state, no lost parts. */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlayerExclusionGameTests {
    private static final String ARENA = "arena";

    private PlayerExclusionGameTests() {}

    private static Player survivalPlayer(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 pos = helper.absoluteVec(new Vec3(4.5, 2.0, 4.5));
        player.moveTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
        return player;
    }

    @GameTest(template = ARENA, timeoutTicks = 60)
    public static void playersTakeOnlyNormalDamage(GameTestHelper helper) {
        helper.assertTrue(!DismembermentConfig.ALLOW_PLAYER_DISMEMBERMENT.get(), "players must be excluded by default");
        Player player = survivalPlayer(helper);
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(4.5, 2.0, 6.5));
        float before = player.getHealth();
        // a mob blow, a sword blow from another player, and an arrow
        player.hurt(player.damageSources().mobAttack(zombie), 4.0F);
        player.invulnerableTime = 0;
        Player other = helper.makeMockPlayer(GameType.SURVIVAL);
        other.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_SWORD));
        player.hurt(player.damageSources().playerAttack(other), 6.0F);
        player.invulnerableTime = 0;
        Arrow arrow = new Arrow(helper.getLevel(), player.getX(), player.getY() + 1.0, player.getZ() - 2.0, new ItemStack(Items.ARROW), null);
        player.hurt(player.damageSources().arrow(arrow, other), 3.0F);
        helper.assertTrue(player.getHealth() < before, "the player takes normal damage");
        helper.assertTrue(!player.hasData(ModRegistries.BODY_STATE.get()), "no body-part state may be attached to a player");
        helper.assertTrue(!DismembermentApi.sever(player, BodyPart.RIGHT_ARM, other), "the API must refuse to sever a player");
        CombatStates.stagger(player, 20);
        helper.assertTrue(!CombatStates.has(player, net.realisticdismemberment.combat.CombatState.STAGGER), "no combat states on players");
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(DetachedPartEntity.class, helper.getBounds().inflate(2)).isEmpty(),
                "no detached part from a player");
        // the body-state accessor never attaches anything to a player either
        BodyStates.get(player);
        helper.assertTrue(!player.hasData(ModRegistries.BODY_STATE.get()), "BodyStates.get must not attach state to a player");
        other.discard();
        player.discard();
        helper.succeed();
    }

    /** Only the dedicated master switch brings players back, and only with its own sub-options. */
    @GameTest(template = ARENA, timeoutTicks = 20, batch = "player_opt_in")
    public static void explicitOptIn(GameTestHelper helper) {
        Player player = survivalPlayer(helper);
        DismembermentConfig.PLAYER_LIMB_DAMAGE.set(true);
        DismembermentConfig.PLAYER_SEVERING.set(true);
        helper.assertTrue(!net.realisticdismemberment.core.ParticipationPolicy.participates(player),
                "per-player options alone must not enable players");
        DismembermentConfig.ALLOW_PLAYER_DISMEMBERMENT.set(true);
        try {
            helper.assertTrue(net.realisticdismemberment.core.ParticipationPolicy.participates(player), "master switch + option enables players");
        } finally {
            DismembermentConfig.ALLOW_PLAYER_DISMEMBERMENT.set(false);
            DismembermentConfig.PLAYER_LIMB_DAMAGE.set(false);
            DismembermentConfig.PLAYER_SEVERING.set(false);
        }
        player.discard();
        helper.succeed();
    }
}
