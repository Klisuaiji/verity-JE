package varmite.verity.event;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import varmite.verity.Verity;
import varmite.verity.entity.ModEntities;
import varmite.verity.entity.demon.VerityDemonEntity;

/**
 * One-shot "there is something outside the window" scare.
 *
 * <p>At night (day time {@code >= 120000}), at most once per player (tracked with the
 * {@value #DONE_TAG} scoreboard-free tag), this spawns a single demon:
 * <ul>
 *   <<li>indoors: just outside the nearest glass block/pane within 5 blocks of the player;</li>
 *   <li>outdoors: roughly 24 blocks in front of the player, on the first standable spot
 *       found by scanning down from the player's Y level.</li>
 * </ul>
 * The demon is created in state {@code 0} (stare/approach), so it does not immediately
 * attack — it waits for the player to look at it, exactly like the scripted scare.
 */
@EventBusSubscriber(modid = Verity.MOD_ID)
public final class DemonWindowSpawner {

    /** Tag set on the player once the scare has fired, so it never repeats for them. */
    private static final String DONE_TAG = "verity_window_scare_done";
    /** Day time from which the scare may fire (dusk). */
    private static final long NIGHT_START = 120000L;
    /** Only evaluate every N game ticks to keep the per-player cost negligible. */
    private static final long CHECK_INTERVAL = 100L;
    /** Horizontal radius (blocks) searched for a glass block when the player is indoors. */
    private static final int WINDOW_RADIUS = 5;
    /** Distance in front of the player used for the outdoor variant. */
    private static final double OUTDOOR_DISTANCE = 24.0;

    private DemonWindowSpawner() {
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        Level level = player.level();
        if (level.isClientSide()) {
            return;
        }
        if (level.dayTime() < NIGHT_START) {
            return;
        }
        if (player.getTags().contains(DONE_TAG)) {
            return;
        }
        if (level.getGameTime() % CHECK_INTERVAL != 0L) {
            return;
        }

        if (!level.canSeeSky(player.blockPosition())) {
            spawnAtWindow(player, level);
        } else {
            spawnInFrontOfPlayer(player, level);
        }
    }

    /**
     * Indoor variant: walks a small cube around the player, finds a glass block or pane and
     * places the demon on the far side of it (outside the building).
     */
    private static void spawnAtWindow(Player player, Level level) {
        BlockPos playerPos = player.blockPosition();
        for (int x = -WINDOW_RADIUS; x <= WINDOW_RADIUS; ++x) {
            for (int y = -1; y <= 2; ++y) {
                for (int z = -WINDOW_RADIUS; z <= WINDOW_RADIUS; ++z) {
                    BlockPos checkPos = playerPos.offset(x, y, z);
                    if (!isWindow(level.getBlockState(checkPos))) {
                        continue;
                    }
                    // Push the spawn one and a half blocks outward, so it stands outside the glass.
                    Vec3 outward = new Vec3(checkPos.getX() - player.getX(), 0.0, checkPos.getZ() - player.getZ()).normalize();
                    BlockPos spawnPos = checkPos.offset((int) Math.round(outward.x * 1.5), 0, (int) Math.round(outward.z * 1.5));
                    if (level.getBlockState(spawnPos).blocksMotion() || !level.getBlockState(spawnPos.below()).blocksMotion()) {
                        continue;
                    }
                    VerityDemonEntity demon = ModEntities.VERITY_DEMON_ENTITY.get().create(level);
                    if (demon == null) {
                        continue;
                    }
                    demon.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 0.0f, 0.0f);
                    demon.getLookControl().setLookAt(player, 180.0f, 180.0f);
                    demon.setDemonState(0);
                    demon.setHuntPhase(0);
                    pushToMidnight(level);
                    level.addFreshEntity(demon);
                    player.addTag(DONE_TAG);
                    return;
                }
            }
        }
    }

    /**
     * Outdoor variant: places the demon ~24 blocks ahead of the player, on the ground.
     */
    private static void spawnInFrontOfPlayer(Player player, Level level) {
        Vec3 lookVec = player.getLookAngle();
        BlockPos targetPos = BlockPos.containing(
                player.getX() - lookVec.x * OUTDOOR_DISTANCE,
                player.getY(),
                player.getZ() - lookVec.z * OUTDOOR_DISTANCE);

        // Scan downwards for a free spot standing on solid ground; fall back to the heightmap.
        BlockPos spawnPos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, targetPos);
        for (int yOffset = 5; yOffset >= -15; --yOffset) {
            BlockPos candidate = targetPos.offset(0, yOffset, 0);
            if (level.getBlockState(candidate).blocksMotion() || !level.getBlockState(candidate.below()).blocksMotion()) {
                continue;
            }
            spawnPos = candidate;
            break;
        }

        VerityDemonEntity demon = ModEntities.VERITY_DEMON_ENTITY.get().create(level);
        if (demon == null) {
            return;
        }
        demon.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, 0.0f, 0.0f);
        demon.setDemonState(0);
        demon.setHuntPhase(1);
        pushToMidnight(level);
        level.addFreshEntity(demon);
        player.addTag(DONE_TAG);
    }

    /** True for glass blocks and glass panes (any colour), without string matching block ids. */
    private static boolean isWindow(BlockState state) {
        return state.is(BlockTags.IMPERMEABLE) || state.getBlock() instanceof IronBarsBlock;
    }

    /**
     * Moves the world clock to midnight, but only while it is still daytime.
     *
     * <p>The upstream script forces {@code 18000} unconditionally, which rewinds the whole
     * world clock for everyone whenever a player triggers the scare. Restricting the jump to
     * daytime keeps the intended "it is suddenly pitch black" effect without pinning the
     * world at midnight for repeated triggers.
     */
    private static void pushToMidnight(Level level) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        long timeOfDay = serverLevel.dayTime() % 24000L;
        if (timeOfDay < NIGHT_START) {
            serverLevel.setDayTime(serverLevel.dayTime() - timeOfDay + 18000L);
        }
    }
}
