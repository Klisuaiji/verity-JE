package varmite.verity.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import varmite.verity.entity.ModEntities;
import varmite.verity.entity.verity.VerityEntity;
import varmite.verity.event.ModEvents;
import varmite.verity.event.WorldSpawnData;

/**
 * Recovery commands.
 *
 * <ul>
 *   <li>{@code /recoververity} — re-spawns Verity next to the caller when the companion
 *       was lost (void, crash, deleted entity). One hour cooldown per server session.</li>
 *   <li>{@code /clear_history} — wipes the AI chat memory of this world (operator only,
 *       because the memory is world-wide).</li>
 * </ul>
 */
public final class RecoverVerityCommand {
    /** Cooldown between two recoveries, in milliseconds. */
    private static final long COOLDOWN_MS = 3_600_000L;
    private static long lastUseTime;

    private RecoverVerityCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("recoververity").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            ServerLevel level = player.serverLevel();
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof VerityEntity) {
                    player.sendSystemMessage(Component.translatable("verity.msg.recover_already"));
                    return 0;
                }
            }
            long remaining = COOLDOWN_MS - (System.currentTimeMillis() - lastUseTime);
            if (remaining > 0L) {
                long hours = remaining / 3_600_000L;
                long minutes = remaining % 3_600_000L / 60_000L;
                long seconds = remaining % 60_000L / 1_000L;
                player.sendSystemMessage(Component.translatable("verity.msg.recover_cooldown",
                        hours, minutes, seconds));
                return 0;
            }
            VerityEntity verity = ModEntities.VERITY_ENTITY.get()
                    .spawn(level, player.blockPosition().offset(1, 0, 1), MobSpawnType.COMMAND);
            if (verity == null) {
                player.sendSystemMessage(Component.translatable("verity.msg.recover_failed"));
                return 0;
            }
            lastUseTime = System.currentTimeMillis();
            verity.setVariant("happy");
            verity.setOwnerUUID(player.getUUID());
            ModEvents.setVerity(verity);
            player.sendSystemMessage(Component.translatable("verity.msg.recover_success"));
            return 1;
        }));

        dispatcher.register(Commands.literal("clear_history")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    WorldSpawnData data = WorldSpawnData.get(player.serverLevel());
                    data.chatHistory.clear();
                    data.setDirty();
                    context.getSource().sendSuccess(() -> Component.literal("Chat history cleared."), false);
                    return 1;
                }));
    }
}
