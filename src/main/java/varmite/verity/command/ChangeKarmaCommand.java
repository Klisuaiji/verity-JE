package varmite.verity.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import varmite.verity.event.ModEvents;

/**
 * {@code /changekarma <value>} — operator-only utility used while debugging karma driven
 * behaviour (box drops, HUD thresholds, expression changes).
 *
 * <p>Command handlers already run on the server thread, so the value is applied directly
 * instead of being re-scheduled through {@code MinecraftServer#execute}.
 */
public final class ChangeKarmaCommand {

    private ChangeKarmaCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("changekarma")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("karma", IntegerArgumentType.integer((int) ModEvents.KARMA_MIN, (int) ModEvents.KARMA_MAX))
                        .executes(context -> {
                            int karma = IntegerArgumentType.getInteger(context, "karma");
                            // Apply the new value and push it to every connected client,
                            // then echo it back to whoever ran the command.
                            ModEvents.setAndSyncKarma(context.getSource().getLevel(), (float) karma);
                            context.getSource().sendSuccess(() -> Component.literal("Karma updated to " + karma + "."), false);
                            return 1;
                        })));
    }
}
