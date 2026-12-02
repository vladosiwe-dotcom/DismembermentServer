package net.realisticdismemberment.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.Stance;
import net.realisticdismemberment.combat.server.ServerAttackController;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Damage balance against vanilla, for every vanilla melee weapon: the damage per second of fast swinging (full combos of
 * quick blows, recovery included) must stay near vanilla's (attack damage x attacks per second), the offensive stance
 * may add a little, and a heavy blow may hit harder than one vanilla swing but not absurdly.
 */
@GameTestHolder(RealisticDismemberment.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BalanceGameTests {
    private BalanceGameTests() {}

    private record Row(String weapon, double vanillaHit, double vanillaDps, double lightDps, double offensiveDps, double heavyHit, double heavyDps) {}

    private static Row measure(GameTestHelper helper, Item item) {
        Player player = DirectionalCombatGameTests.attacker(helper, 4.5, new ItemStack(item));
        Guard.clear(player);
        WeaponCombatProfile p = WeaponProfileRegistry.of(player.getMainHandItem());
        double hit = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        double speed = player.getAttributeValue(Attributes.ATTACK_SPEED);
        int n = DismembermentConfig.COMBO_MAX.get();
        double comboSeconds = ServerAttackController.comboMsPerBlow(p) * n / 1000.0;
        double light = 0.0;
        for (int i = 0; i < n; i++) {
            light += hit * ServerAttackController.damageMultiplier(player, p, 0.0F, false, i);
        }
        Guard.setStance(player, Stance.OFFENSIVE);
        double offensive = 0.0;
        for (int i = 0; i < n; i++) {
            offensive += hit * ServerAttackController.damageMultiplier(player, p, 0.0F, false, i);
        }
        // the offensive stance also winds up quicker
        double offensiveSeconds = comboSeconds - n * ServerAttackController.windupMinMs(p) * (1.0 - Guard.mods(player).windup()) * 0.8 / 1000.0;
        Guard.setStance(player, Stance.NEUTRAL);
        double heavy = hit * ServerAttackController.damageMultiplier(player, p, 1.0F, true, 0);
        double heavySeconds = (ServerAttackController.windupMaxMs(p) + 50 + ServerAttackController.activeMs(p) + ServerAttackController.recoveryMs(p)) / 1000.0;
        return new Row(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getPath(), hit, hit * speed, light / comboSeconds,
                offensive / offensiveSeconds, heavy, heavy / heavySeconds);
    }

    @GameTest(template = "arena", timeoutTicks = 20)
    public static void damageStaysNearVanilla(GameTestHelper helper) {
        Item[] weapons = {Items.WOODEN_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, Items.STONE_AXE, Items.IRON_AXE,
                Items.NETHERITE_AXE, Items.MACE, Items.TRIDENT};
        StringBuilder table = new StringBuilder("\nweapon            vanilla hit  vanilla/s  quick/s (x)    offensive/s (x)  heavy hit (x)   heavy/s");
        java.util.List<Row> rows = new java.util.ArrayList<>();
        for (Item item : weapons) {
            rows.add(measure(helper, item));
        }
        for (Row r : rows) {
            table.append(String.format("%n%-16s %8.1f %10.1f %8.1f (%.2f) %9.1f (%.2f) %9.1f (%.2f) %8.1f", r.weapon(), r.vanillaHit(), r.vanillaDps(),
                    r.lightDps(), r.lightDps() / r.vanillaDps(), r.offensiveDps(), r.offensiveDps() / r.vanillaDps(), r.heavyHit(), r.heavyHit() / r.vanillaHit(),
                    r.heavyDps()));
        }
        RealisticDismemberment.LOGGER.info("Damage balance (torso, no crit, no armour):{}", table);
        for (Row r : rows) {
            double light = r.lightDps() / r.vanillaDps();
            double offensive = r.offensiveDps() / r.vanillaDps();
            double heavy = r.heavyHit() / r.vanillaHit();
            helper.assertTrue(light >= 0.7 && light <= 1.15, r.weapon() + ": quick swinging " + light + "x vanilla damage per second");
            helper.assertTrue(offensive <= 1.3, r.weapon() + ": offensive stance " + offensive + "x vanilla");
            helper.assertTrue(heavy >= 1.0 && heavy <= 1.45, r.weapon() + ": a heavy blow " + heavy + "x one vanilla swing");
            helper.assertTrue(r.heavyDps() <= r.vanillaDps() * 1.15, r.weapon() + ": heavy blows only are not faster damage than vanilla");
        }
        helper.succeed();
    }
}
