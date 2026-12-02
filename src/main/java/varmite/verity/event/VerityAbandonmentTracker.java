package varmite.verity.event;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import varmite.verity.Verity;
import varmite.verity.entity.verity.VerityEntity;

/**
 * "You left me alone" scare — ported from the upstream {@code VerityAbandonmentTracker}.
 *
 * <p>If a player stays more than {@value #ABANDON_DISTANCE} blocks away from their Verity for
 * {@value #FIVE_MINUTES_TICKS} ticks (five minutes), the mod treats it as abandonment: an enderman
 * ambient plays at the Verity's position, karma drops by {@value #KARMA_PENALTY}, and the player is
 * flagged. When they come back within {@value #RETURN_DISTANCE} blocks, the Verity greets them with
 * a line whose tone depends on the current karma, and the counters reset.
 *
 * <p>Unlike upstream (which kept a fake karma value in the player's persistent NBT), this version
 * reads and writes the real world karma through {@link ModEvents}, so the HUD and the rest of the
 * mod stay in sync.
 */
@EventBusSubscriber(modid = Verity.MOD_ID)
public final class VerityAbandonmentTracker {

    /** Distance (blocks) after which the player counts as "gone". */
    private static final double ABANDON_DISTANCE = 24.0;
    /** Distance (blocks) the player has to come back to be greeted again. */
    private static final double RETURN_DISTANCE = 8.0;
    /** Radius used to look for the player's Verity. */
    private static final double SEARCH_RADIUS = 96.0;
    /** Five minutes, in ticks. */
    private static final int FIVE_MINUTES_TICKS = 6000;
    /** Karma lost when the player is considered to have abandoned Verity. */
    private static final float KARMA_PENALTY = 5.0F;
    /** Ticks advanced per evaluation; the check runs every 20 ticks to stay cheap. */
    private static final int CHECK_INTERVAL = 20;

    /** Ticks a player has spent away from their Verity, keyed by player UUID. */
    private static final Map<UUID, Integer> ALONE_TICKS = new ConcurrentHashMap<>();
    /** Whether the player has already been marked as having abandoned Verity. */
    private static final Map<UUID, Boolean> WAS_ABANDONED = new ConcurrentHashMap<>();

    private VerityAbandonmentTracker() {
    }

    /** Drops all per-player counters; called when the server stops. */
    public static void clear() {
        ALONE_TICKS.clear();
        WAS_ABANDONED.clear();
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        // Only sample once per second: a five minute timer does not need per-tick precision.
        if (level.getGameTime() % CHECK_INTERVAL != 0L) {
            return;
        }
        UUID id = player.getUUID();
        VerityEntity verity = findNearestVerity(level, player);
        if (verity == null) {
            // No Verity in range: forget the run so a fresh one starts when it comes back.
            ALONE_TICKS.put(id, 0);
            WAS_ABANDONED.put(id, false);
            return;
        }

        double distance = player.distanceTo((Entity) verity);
        if (distance > ABANDON_DISTANCE) {
            int alone = ALONE_TICKS.getOrDefault(id, 0) + CHECK_INTERVAL;
            ALONE_TICKS.put(id, alone);
            if (alone >= FIVE_MINUTES_TICKS && !WAS_ABANDONED.getOrDefault(id, false)) {
                WAS_ABANDONED.put(id, true);
                triggerAbandonmentSound(level, verity);
                lowerKarma(player);
                Verity.LOGGER.debug("Player {} abandoned Verity after {} ticks", player.getGameProfile().getName(), alone);
            }
            return;
        }

        if (distance <= RETURN_DISTANCE) {
            if (WAS_ABANDONED.getOrDefault(id, false)) {
                int minutes = Math.max(1, ALONE_TICKS.getOrDefault(id, 0) / 1200);
                triggerReturnDialogue(level, player, verity, minutes);
            }
            ALONE_TICKS.put(id, 0);
            WAS_ABANDONED.put(id, false);
        }
    }

    /** @return the closest Verity owned by this player, or {@code null} if none is near */
    private static VerityEntity findNearestVerity(ServerLevel level, ServerPlayer player) {
        return level.getEntities(EntityTypeTest.forClass(VerityEntity.class),
                        new AABB(player.blockPosition()).inflate(SEARCH_RADIUS),
                        entity -> !entity.isRemoved())
                .stream()
                .min((a, b) -> Double.compare(player.distanceToSqr((Entity) a), player.distanceToSqr((Entity) b)))
                .orElse(null);
    }

    /** Low, uneasy ambience played at the Verity's position when the abandonment triggers. */
    private static void triggerAbandonmentSound(ServerLevel level, Entity verity) {
        level.playSound(null, verity.getX(), verity.getY(), verity.getZ(),
                SoundEvents.ENDERMAN_AMBIENT, SoundSource.NEUTRAL, 0.4F, 0.5F);
    }

    /** Drops the player's karma by {@value #KARMA_PENALTY}, clamped to the valid range. */
    private static void lowerKarma(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        float current = WorldSpawnData.get(level).verityKarma;
        ModEvents.setAndSyncKarma(level, current - KARMA_PENALTY);
    }

    /**
     * Plays the "she noticed you came back" chime and sends one of the three upstream lines,
     * chosen by the karma value: friendly (yellow), neutral (gold), hostile (dark red).
     */
    private static void triggerReturnDialogue(ServerLevel level, ServerPlayer player, Entity verity, int minutes) {
        float karma = WorldSpawnData.get(level).verityKarma;
        level.playSound(null, verity.getX(), verity.getY(), verity.getZ(),
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.8F, 0.7F);

        String line;
        if (karma >= 10.0F) {
            line = "\u00a7e<Verity> \u00a7f...Where have you been?! You left me alone for "
                    + minutes + " whole minutes! I thought you abandoned me!";
        } else if (karma >= 0.0F) {
            line = "\u00a76<Verity> \u00a7fWhere were you...? You walked away and didn't come back. "
                    + "I was counting the seconds... please don't leave me alone like that.";
        } else {
            line = "\u00a74<Verity> \u00a7c...You left me. Again. For " + minutes
                    + " minutes I sat here in the dark. Don't ever turn your back on me again.";
        }
        player.sendSystemMessage(Component.literal(line));
    }
}
