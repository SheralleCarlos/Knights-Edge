package com.sheralle.knightsedge.event;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.casting.CastingBurnCurve;
import com.sheralle.knightsedge.casting.CastingHeat;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Locale;

public class KnightsEdgeCommandEvents {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("knightsedge")
                        .then(Commands.literal("casting_burn_curve")
                                .then(Commands.literal("get").executes(this::runGetCastingBurnCurve))
                                .then(Commands.literal("set").requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("minimum", IntegerArgumentType.integer(0, CastingHeat.MAX_TEMPERATURE - 1))
                                                .then(Commands.argument("maximum", IntegerArgumentType.integer(1, CastingHeat.MAX_TEMPERATURE))
                                                        .executes(this::runSetCastingBurnCurve))))
                                .then(Commands.literal("reset").requires(source -> source.hasPermission(2))
                                        .executes(context -> applyCastingBurnCurve(context, new CastingBurnCurve.Domain(0, CastingHeat.MAX_TEMPERATURE)))))
                        .then(Commands.literal("undead_repair")
                                .then(Commands.literal("get")
                                        .executes(this::runGetUndeadRepairBaseChance))
                                .then(Commands.literal("set")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 1.0D))
                                                .executes(this::runSetUndeadRepairBaseChance)))
                                .then(Commands.literal("reset")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(this::runResetUndeadRepairBaseChance)))
        );
    }

    private int runGetCastingBurnCurve(CommandContext<CommandSourceStack> context) {
        var domain = KnightsEdgeConfig.getCastingBurnDomain();
        context.getSource().sendSuccess(() -> Component.translatable("command.knights_edge.casting_burn_curve.get",
                domain.minimumC(), domain.maximumC()), false);
        return 1;
    }

    private int runSetCastingBurnCurve(CommandContext<CommandSourceStack> context) {
        int minimum = IntegerArgumentType.getInteger(context, "minimum");
        int maximum = IntegerArgumentType.getInteger(context, "maximum");
        if (minimum >= maximum) {
            context.getSource().sendFailure(Component.translatable("command.knights_edge.casting_burn_curve.invalid"));
            return 0;
        }
        return applyCastingBurnCurve(context, new CastingBurnCurve.Domain(minimum, maximum));
    }

    private int applyCastingBurnCurve(CommandContext<CommandSourceStack> context, CastingBurnCurve.Domain domain) {
        try {
            KnightsEdgeConfig.setCastingBurnDomain(domain);
        } catch (IOException | IllegalArgumentException exception) {
            LOGGER.error("Failed to persist casting burn curve domain", exception);
            context.getSource().sendFailure(Component.translatable("command.knights_edge.casting_burn_curve.persist_failed"));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("command.knights_edge.casting_burn_curve.set",
                domain.minimumC(), domain.maximumC()), true);
        return 1;
    }

    private int runGetUndeadRepairBaseChance(CommandContext<CommandSourceStack> context) {
        double currentValue = KnightsEdgeConfig.getUndeadRepairBaseChance();
        context.getSource().sendSuccess(
                () -> Component.translatable("command.knights_edge.undead_repair.get", formatDouble(currentValue)),
                false
        );
        return 1;
    }

    private int runSetUndeadRepairBaseChance(CommandContext<CommandSourceStack> context) {
        double value = DoubleArgumentType.getDouble(context, "value");
        KnightsEdgeConfig.setUndeadRepairBaseChance(value);
        try {
            KnightsEdgeConfig.persistUndeadRepairBaseChance();
        } catch (IOException exception) {
            LOGGER.error("Failed to persist undead_repair_base_chance={}", formatDouble(value), exception);
            context.getSource().sendFailure(Component.translatable(
                    "command.knights_edge.undead_repair.persist_failed",
                    formatDouble(value),
                    exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()
            ));
            return 0;
        }

        context.getSource().sendSuccess(
                () -> Component.translatable("command.knights_edge.undead_repair.set", formatDouble(value)),
                true
        );
        return 1;
    }

    private int runResetUndeadRepairBaseChance(CommandContext<CommandSourceStack> context) {
        KnightsEdgeConfig.resetUndeadRepairBaseChance();
        try {
            KnightsEdgeConfig.persistResetUndeadRepairBaseChance();
        } catch (IOException exception) {
            LOGGER.error("Failed to reset undead_repair_base_chance", exception);
            context.getSource().sendFailure(Component.translatable(
                    "command.knights_edge.undead_repair.reset_failed",
                    formatDouble(KnightsEdgeConfig.getUndeadRepairBaseChance()),
                    exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()
            ));
            return 0;
        }

        context.getSource().sendSuccess(
                () -> Component.translatable(
                        "command.knights_edge.undead_repair.reset",
                        formatDouble(KnightsEdgeConfig.getUndeadRepairBaseChance())
                ),
                true
        );
        return 1;
    }

    private static String formatDouble(double value) {
        return String.format(Locale.ROOT, "%.4f", value)
                .replaceAll("0+$", "")
                .replaceAll("\\.$", ".0");
    }
}
