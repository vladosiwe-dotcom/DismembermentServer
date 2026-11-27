package net.realisticdismemberment.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.util.Arrays;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.core.DamageProcessor;
import net.realisticdismemberment.core.DismembermentCore;
import net.realisticdismemberment.core.InjuryOutcome;
import net.realisticdismemberment.detached.DetachedPartTracker;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;

/**
 * {@code /dismemberment status|sever|heal|count}: inspection and testing tools for operators.
 */
public final class DismembermentCommand {
    private static final SimpleCommandExceptionType UNSUPPORTED = new SimpleCommandExceptionType(Component.literal("That creature is not supported"));
    private static final SimpleCommandExceptionType UNKNOWN_PART = new SimpleCommandExceptionType(Component.literal("Unknown body part"));

    private DismembermentCommand() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("dismemberment")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("status")
                        .then(Commands.argument("target", EntityArgument.entity()).executes(DismembermentCommand::status)))
                .then(Commands.literal("sever")
                        .then(Commands.argument("target", EntityArgument.entity())
                                .then(Commands.argument("part", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.stream(BodyPart.values()).map(BodyPart::id), b))
                                        .executes(DismembermentCommand::sever))))
                .then(Commands.literal("heal")
                        .then(Commands.argument("target", EntityArgument.entity()).executes(DismembermentCommand::heal)))
                .then(Commands.literal("count").executes(DismembermentCommand::count)));
    }

    private static LivingEntity living(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Entity entity = EntityArgument.getEntity(ctx, "target");
        if (!(entity instanceof LivingEntity living) || AdapterRegistry.find(living) == null) {
            throw UNSUPPORTED.create();
        }
        return living;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LivingEntity target = living(ctx);
        CreatureAdapter adapter = AdapterRegistry.find(target);
        BodyState state = BodyStates.get(target);
        StringBuilder sb = new StringBuilder(target.getName().getString()).append(" [").append(adapter.id()).append("]");
        for (BodyPart part : BodyPart.values()) {
            if (adapter.layout(target).has(part)) {
                sb.append("\n  ").append(part.id()).append(": ").append(state.condition(part))
                        .append(String.format(" %.0f%%", state.healthRatio(part) * 100.0F));
            }
        }
        sb.append("\n  prone: ").append(BehaviorController.isProne(target));
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static int sever(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LivingEntity target = living(ctx);
        BodyPart part = BodyPart.byId(StringArgumentType.getString(ctx, "part"));
        if (part == null) {
            throw UNKNOWN_PART.create();
        }
        if (!net.realisticdismemberment.api.DismembermentApi.sever(target, part, ctx.getSource().getEntity())) {
            throw UNSUPPORTED.create();
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Severed " + part.id()), true);
        return 1;
    }

    private static int heal(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LivingEntity target = living(ctx);
        BodyState state = BodyStates.get(target);
        state.reset();
        CreatureAdapter adapter = AdapterRegistry.find(target);
        BehaviorController.refresh(target, adapter, state);
        DismembermentCore.markDirty(target, true);
        ctx.getSource().sendSuccess(() -> Component.literal("Restored " + target.getName().getString()), true);
        return 1;
    }

    private static int count(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        int n = DetachedPartTracker.count(level);
        ctx.getSource().sendSuccess(() -> Component.literal("Detached parts in " + level.dimension().location() + ": " + n), false);
        return n;
    }
}
