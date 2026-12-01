package varmite.verity.event;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ServerChatEvent;
import varmite.verity.Verity;
import varmite.verity.entity.verity.VerityEntity;

/**
 * Lets a player talk a monstrous (post–day 2) Verity back into its friendly form by typing
 * specific phrases in chat while standing close to it.
 *
 * <p>Flow (ported from upstream, unchanged):
 * <ul>
 *   <li>The Verity must have "seen" the player look at it at least once
 *       ({@link VerityEntity#hasPlayerLooked}).</li>
 *   <li>"I came back for you" calms it instantly (bond route).</li>
 *   <li>"I'm sorry" / "please forgive me" works only after three apologies.</li>
 *   <li>When the plea succeeds the chat message is cancelled so other players do not see it,
 *       the Verity turns friendly and its apology counter is reset.</li>
 * </ul>
 *
 * <p>Only English phrases are recognised, matching the upstream script.
 */
@EventBusSubscriber(modid = Verity.MOD_ID)
public final class VerityPleadingHandler {

    /** How far (blocks) the player may stand from the Verity and still be heard. */
    private static final double PLEAD_DISTANCE = 10.0;
    /** Search radius used to find candidate Verities around the chatting player. */
    private static final double SEARCH_RADIUS = 60.0;
    /** Number of apologies required for the "sorry" route. */
    private static final int APOLOGIES_REQUIRED = 3;

    private VerityPleadingHandler() {
    }

    @SubscribeEvent
    public static void onServerChat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        String message = event.getMessage().getString().toLowerCase();
        List<VerityEntity> nearby = player.serverLevel().getEntities(
                EntityTypeTest.forClass(VerityEntity.class),
                new AABB(player.blockPosition()).inflate(SEARCH_RADIUS),
                entity -> true);

        for (VerityEntity verity : nearby) {
            // Only a monstrous Verity can be talked down.
            if (!verity.isMonstrous()) {
                continue;
            }
            double distance = player.distanceTo((Entity) verity);
            if (distance > PLEAD_DISTANCE) {
                player.sendSystemMessage(Component.translatable("verity.msg.plead_closer"));
                continue;
            }
            if (!verity.hasPlayerLooked(player.getUUID())) {
                player.sendSystemMessage(Component.translatable("verity.msg.plead_look"));
                continue;
            }
            if (!handlePlea(event, player, verity, message)) {
                continue;
            }
            // Plea accepted: turn the Verity friendly and swallow the chat message.
            verity.setMonstrous(false);
            verity.setApologyCount(0);
            verity.clearPlayersWhoLooked();
            verity.setVariant("happy");
            verity.pleadingTimer = -1;
            event.setCanceled(true);
            return;
        }
    }

    /**
     * Evaluates a single chat line against the plea phrases and reports the result to the player.
     *
     * @return {@code true} when the plea succeeded and the Verity should be calmed
     */
    private static boolean handlePlea(ServerChatEvent event, ServerPlayer player, VerityEntity verity, String message) {
        if (message.contains("i came back for you")) {
            player.sendSystemMessage(Component.translatable("verity.msg.plead_bond"));
            return true;
        }
        if (message.contains("i'm sorry") || message.contains("i am sorry") || message.contains("please forgive me")) {
            int apologies = verity.getApologyCount() + 1;
            verity.setApologyCount(apologies);
            if (apologies >= APOLOGIES_REQUIRED) {
                player.sendSystemMessage(Component.translatable("verity.msg.plead_apology"));
                return true;
            }
            player.sendSystemMessage(Component.translatable("verity.msg.plead_agitated", apologies));
        }
        return false;
    }
}
