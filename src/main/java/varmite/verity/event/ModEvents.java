package varmite.verity.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemExpireEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import varmite.verity.Verity;
import varmite.verity.VerityConfig;
import varmite.verity.command.ChangeKarmaCommand;
import varmite.verity.command.RecoverVerityCommand;
import varmite.verity.command.VerityFaceCommand;
import varmite.verity.entity.ModEntities;
import varmite.verity.entity.demon.VerityDemonEntity;
import varmite.verity.entity.llm.AiManager;
import varmite.verity.entity.llm.store.chat.ChatMemoryManager;
import varmite.verity.entity.llm.store.memory.VerityMemoryManager;
import varmite.verity.entity.verity.VerityEntity;
import varmite.verity.entity.veritybox.BoxEntity;
import varmite.verity.environment.items.ModItems;
import varmite.verity.environment.sounds.ModSounds;
import varmite.verity.network.KarmaSyncS2CPacket;
import varmite.verity.network.PlayTtsPayload;
import varmite.verity.triggers.ModTriggers;

/**
 * All gameplay-side (GAME bus) event handlers of the mod.
 *
 * <p>Besides the event plumbing this class owns the few pieces of global state the
 * original design keeps in static fields:
 *
 * <ul>
 *   <li>{@link #hasSpawned} / {@link #verityEntity} — the one Verity instance the story
 *       follows. This is a single-player-first design; null checks are mandatory because
 *       the field may briefly point at a removed entity.</li>
 *   <li>{@link #timeWillSpawn} / {@link #transformFollowingDay} — the "turn into the
 *       demon on the next day" contract driven by the AI tools.</li>
 *   <li>Karma, mirrored into {@link WorldSpawnData} (persistent) and pushed to every
 *       client as {@link KarmaSyncS2CPacket}.</li>
 * </ul>
 */
@EventBusSubscriber(modid = Verity.MOD_ID)
public class ModEvents {
    /** Lowest reachable karma (hostile). */
    public static final float KARMA_MIN = 0.0F;
    /** Highest reachable karma (friendly). */
    public static final float KARMA_MAX = 20.0F;
    /** Karma below this counts as "bad" for the disposition prompt and advancements. */
    public static final float KARMA_BAD = 7.0F;
    /** Karma above this counts as "good". */
    public static final float KARMA_GOOD = 14.0F;

    /** True once a Verity entity has entered the world. */
    public static boolean hasSpawned = false;
    /** Day the "transform next day" promise resolves on. */
    public static long timeWillSpawn;
    /** The Verity instance the story currently follows (nullable, never trusted blindly). */
    public static VerityEntity verityEntity;
    /** Set when the player asked Verity (through the AI tools) to transform next day. */
    public static boolean transformFollowingDay;
    /** Mirrors the "start_following"/"stop_following" AI tools; the follow goal reads it. */
    public static boolean followPlayer = true;
    /** Set while a demon is in the world; the AI prompt uses it for the "one word" mode. */
    public static boolean isMonstrous;

    private static int idleChatTimer = 3600;
    private static int lonelinessTimer = 3000;
    /** Last day the "survived three days" advancement was checked for. */
    private static long lastCheckedDay = -1L;

    /** Cooldown (in game ticks) per Verity UUID for the "it burns" reaction. */
    private static final Map<UUID, Long> HURT_COOLDOWN = new HashMap<>();
    private static final List<ScheduledTask> PENDING_TASKS = Collections.synchronizedList(new ArrayList<>());
    private static final List<ScheduledTask> ACTIVE_TASKS = new ArrayList<>();

    // ------------------------------------------------------------------ helpers

    /** @return the tracked Verity instance, or {@code null} when it is gone/unloaded. */
    public static VerityEntity getVerity() {
        if (verityEntity != null && (verityEntity.isRemoved() || verityEntity.level().isClientSide())) {
            return null;
        }
        return verityEntity;
    }

    public static void setVerity(VerityEntity verity) {
        verityEntity = verity;
        hasSpawned = verity != null;
    }

    /** @return true while the demon form is actually present (used to gate the kill switches). */
    public static boolean isHostile() {
        return isMonstrous && hasSpawned;
    }

    /** Clamps a karma value into the valid range. */
    public static float clampKarma(float value) {
        return Mth.clamp(value, KARMA_MIN, KARMA_MAX);
    }

    /**
     * Adds {@code amount} to the world karma and mirrors the new value to every player.
     * Always call this from the server thread.
     */
    public static void updateAndSyncKarma(ServerLevel level, float amount) {
        WorldSpawnData data = WorldSpawnData.get(level);
        data.verityKarma = clampKarma(data.verityKarma + amount);
        data.setDirty();
        syncKarma(level, data);
        triggerKarmaChange(level);
    }

    /** Fires the {@code karmachange} advancement for every player in the level. */
    private static void triggerKarmaChange(ServerLevel level) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            ModTriggers.KARMA_CHANGE_TRIGGER.get().trigger(player);
        }
    }

    /** Overwrites the world karma and mirrors the new value to every player. */
    public static void setAndSyncKarma(ServerLevel level, float amount) {
        WorldSpawnData data = WorldSpawnData.get(level);
        data.verityKarma = clampKarma(amount);
        data.setDirty();
        syncKarma(level, data);
        triggerKarmaChange(level);
    }

    private static void syncKarma(ServerLevel level, WorldSpawnData data) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, new KarmaSyncS2CPacket((int) data.verityKarma));
        }
    }

    /** Runs {@code action} on a later server tick. Safe to call from any thread. */
    public static void schedule(Runnable action, int delayInTicks) {
        PENDING_TASKS.add(new ScheduledTask(action, delayInTicks));
    }

    /**
     * Items Verity refuses to conjure. Anything gated by progression would turn the
     * dialogue-driven item drops into a cheat, so the list is explicit instead of a tag.
     */
    public static boolean canDropItem(Item item) {
        return item != Items.DIAMOND
                && item != Items.DIAMOND_AXE
                && item != Items.DIAMOND_PICKAXE
                && item != Items.DIAMOND_SWORD
                && item != Items.DIAMOND_SHOVEL
                && item != Items.DIAMOND_HOE
                && item != Items.DIAMOND_HELMET
                && item != Items.DIAMOND_CHESTPLATE
                && item != Items.DIAMOND_LEGGINGS
                && item != Items.DIAMOND_BOOTS
                && item != Items.DIAMOND_BLOCK
                && item != Items.DIAMOND_HORSE_ARMOR
                && item != Items.DIAMOND_ORE
                && item != Items.NETHERITE_INGOT
                && item != Items.NETHERITE_AXE
                && item != Items.NETHERITE_PICKAXE
                && item != Items.NETHERITE_SWORD
                && item != Items.NETHERITE_SHOVEL
                && item != Items.NETHERITE_HOE
                && item != Items.NETHERITE_HELMET
                && item != Items.NETHERITE_CHESTPLATE
                && item != Items.NETHERITE_LEGGINGS
                && item != Items.NETHERITE_BOOTS
                && item != Items.NETHERITE_BLOCK
                && item != Items.ANCIENT_DEBRIS
                && item != Items.NETHERITE_SCRAP
                && item != Items.ENDER_EYE
                && item != Items.END_PORTAL_FRAME
                && item != Items.BLAZE_ROD
                && item != Items.ELYTRA
                && item != Items.NETHER_STAR
                && item != Items.BEACON
                && item != Items.COMMAND_BLOCK
                && item != Items.CHAIN_COMMAND_BLOCK
                && item != Items.REPEATING_COMMAND_BLOCK
                && item != Items.COMMAND_BLOCK_MINECART
                && item != Items.BARRIER
                && item != Items.STRUCTURE_BLOCK
                && item != Items.STRUCTURE_VOID
                && item != Items.LIGHT;
    }

    // ---------------------------------------------------------------- lifecycle

    /**
     * Chat memory and the long-term "facts" store live in the world folder, so they must
     * be (re)initialised before the first AI query of a session. Without this the AI
     * throws {@code IllegalStateException} on every message.
     */
    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        MinecraftServer server = event.getServer();
        ChatMemoryManager.init(server);
        VerityMemoryManager.init(server);
        Verity.LOGGER.info("Verity AI memory initialised for {}", server.getWorldData().getLevelName());
    }

    /** Clears static state so switching worlds in one JVM does not leak stale references. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        verityEntity = null;
        hasSpawned = false;
        isMonstrous = false;
        transformFollowingDay = false;
        timeWillSpawn = 0L;
        HURT_COOLDOWN.clear();
        VerityAbandonmentTracker.clear();
        synchronized (PENDING_TASKS) {
            PENDING_TASKS.clear();
        }
        ACTIVE_TASKS.clear();
        idleChatTimer = 3600;
        lonelinessTimer = 3000;
        lastCheckedDay = -1L;
    }

    @SubscribeEvent
    public static void registerCommands(RegisterCommandsEvent event) {
        RecoverVerityCommand.register(event.getDispatcher());
        ChangeKarmaCommand.register(event.getDispatcher());
        VerityFaceCommand.register(event.getDispatcher());
    }

    // ------------------------------------------------------------------- player

    /**
     * Single login handler: synchronises karma, repairs the legacy chat history, grants
     * the flashlight and — on the very first join of a world — spawns the box.
     */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        WorldSpawnData data = WorldSpawnData.get(level);

        AABB searchBox = player.getBoundingBox().inflate(128.0);
        isMonstrous = !level.getEntities(EntityTypeTest.forClass(VerityDemonEntity.class), searchBox, e -> true)
                .isEmpty();

        // Older builds stored raw model JSON in the chat history; drop those entries.
        for (int i = data.chatHistory.size() - 1; i >= 0; i--) {
            String content = data.chatHistory.getCompound(i).getString("content");
            if (content.toLowerCase().contains("json")) {
                data.chatHistory.remove(i);
            }
        }

        PacketDistributor.sendToPlayer(player, new KarmaSyncS2CPacket((int) data.verityKarma));
        grantFlashlight(player);

        if (level.dimension() != Level.OVERWORLD || data.hasSpawnedEntity) {
            return;
        }
        isMonstrous = false;
        data.verityKarma = 10.0F;
        data.setDirty();
        sendTutorial(player);
        BlockPos spawnPos = findNearestLand(level, player.blockPosition());
        ModEntities.BOX_ENTITY.get().spawn(level, spawnPos, MobSpawnType.MOB_SUMMONED);
        data.hasSpawnedEntity = true;
        data.setDirty();
    }

    private static void grantFlashlight(ServerPlayer player) {
        boolean hasFlashlight = player.getInventory().items.stream()
                .anyMatch(s -> s.is(ModItems.FLASHLIGHT.get()))
                || player.getInventory().offhand.stream().anyMatch(s -> s.is(ModItems.FLASHLIGHT.get()));
        if (!hasFlashlight) {
            player.getInventory().add(new ItemStack(ModItems.FLASHLIGHT.get()));
        }
    }

    private static void sendTutorial(ServerPlayer player) {
        player.sendSystemMessage(Component.translatable("verity.msg.need_help_tutorial"));
        MutableComponent apiTutorial = Component.translatable("verity.msg.groq_tutorial")
                .withStyle(Style.EMPTY
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, "https://youtu.be/_i4O7pyMlks"))
                        .withUnderlined(true))
                .append(Component.translatable("verity.msg.tutorial_easy").withStyle(ChatFormatting.AQUA));
        player.sendSystemMessage(apiTutorial);
        MutableComponent localTutorial = Component.translatable("verity.msg.ollama_tutorial")
                .withStyle(Style.EMPTY
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL,
                                "https://www.youtube.com/watch?v=515I23cVBIM&t=24s"))
                        .withUnderlined(true))
                .append(Component.translatable("verity.msg.tutorial_local").withStyle(ChatFormatting.AQUA));
        player.sendSystemMessage(localTutorial);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        VerityEntity verity = getVerity();
        if (verity != null && verity.getOwnerUUID().isPresent()
                && player.getUUID().equals(verity.getOwnerUUID().get())) {
            // Dying sends the companion back into the inventory instead of losing it.
            player.getInventory().add(createVerityItem(verity));
            verity.discard();
            setVerity(null);
        }
        grantFlashlight(player);
    }

    /** Builds the item form of a Verity instance, preserving its appearance and name. */
    private static ItemStack createVerityItem(VerityEntity verity) {
        ItemStack stack = new ItemStack(ModItems.VERITY_ITEM.get());
        CompoundTag tag = new CompoundTag();
        verity.saveWithoutId(tag);
        tag.putString("VerityVariant", verity.getVariant());
        tag.putString("VerityName", VerityConfig.VERITY_CUSTOM_NAME.get());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        String name = VerityConfig.VERITY_CUSTOM_NAME.get();
        if (!name.endsWith("\u2122")) {
            name += "\u2122";
        }
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    @SubscribeEvent
    public static void onPlayerChat(ServerChatEvent event) {
        VerityEntity verity = getVerity();
        if (!hasSpawned || verity == null) {
            return;
        }
        String message = event.getMessage().getString();
        String customName = VerityConfig.VERITY_CUSTOM_NAME.get();
        if (VerityConfig.REQUIRE_VERITY.get() && !message.toLowerCase().contains(customName.toLowerCase())) {
            return;
        }
        idleChatTimer = 2400 + RandomSource.create().nextInt(2400);
        verity.startTalking(80);
        AiManager.queryAI(verity, "<" + event.getPlayer().getName().getString() + "> " + message,
                event.getPlayer());
    }

    @SubscribeEvent
    public static void onPlayerSleep(CanPlayerSleepEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        AABB searchBox = event.getEntity().getBoundingBox().inflate(64.0);
        if (!event.getEntity().level()
                .getEntities(EntityTypeTest.forClass(VerityDemonEntity.class), searchBox, e -> true)
                .isEmpty()) {
            event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
            event.getEntity().displayClientMessage(Component.translatable("verity.msg.cannot_rest"), true);
        }
    }

    // -------------------------------------------------------------------- damage

    @SubscribeEvent
    public static void onVerityTakeDamage(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof VerityEntity verity) || verity.level().isClientSide()) {
            return;
        }
        boolean burning = event.getSource().is(DamageTypeTags.IS_FIRE)
                || event.getSource().is(DamageTypes.LAVA);
        boolean crushed = event.getSource().is(DamageTypes.IN_WALL)
                || event.getSource().is(DamageTypes.FALLING_BLOCK)
                || event.getSource().is(DamageTypes.FALLING_ANVIL);
        if (!burning && !crushed) {
            return;
        }
        // Verity is otherwise invulnerable; only these two situations produce a reaction.
        event.setNewDamage(0.0F);
        ServerLevel level = (ServerLevel) verity.level();
        MinecraftServer server = verity.getServer();
        if (server == null) {
            return;
        }
        long gameTime = level.getGameTime();
        long lastHurt = HURT_COOLDOWN.getOrDefault(verity.getUUID(), 0L);
        if (gameTime - lastHurt < 100L) {
            return;
        }
        HURT_COOLDOWN.put(verity.getUUID(), gameTime);

        if (burning) {
            String answer = pickBurningLine();
            server.execute(() -> {
                if (!verity.isRemoved()) {
                    PacketDistributor.sendToPlayersTrackingEntityAndSelf(verity,
                            new PlayTtsPayload(verity.getId(), answer));
                }
                updateAndSyncKarma(level, -2.0F);
                if (!VerityConfig.IMMERSIVE_MODE.get()) {
                    server.getPlayerList().broadcastSystemMessage(
                            Component.literal("<" + VerityConfig.VERITY_CUSTOM_NAME.get() + "> " + answer), false);
                }
            });
            return;
        }
        AiManager.queryAI(verity, "<SYSTEM> A heavy block has dropped on verity during this turn", null);
    }

    private static String pickBurningLine() {
        String[] lines = {"IT BURNS", "GET ME OUT OF HERE", "HELP ME IT BURNS", "AGH IT BURNS", "AGH"};
        return lines[RandomSource.create().nextInt(lines.length)];
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (event.getSource().getEntity() instanceof VerityDemonEntity && VerityConfig.CAN_CRASH.get()) {
                player.connection.disconnect(Component.literal("Farewell, " + player.getName().getString())
                        .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
            }
            return;
        }
        if (!(event.getEntity() instanceof VerityDemonEntity demon) || demon.level().isClientSide()) {
            return;
        }
        onDemonDefeated((ServerLevel) demon.level(), demon);
    }

    /** The demon was killed: the story "forgives" the player and the karma resets. */
    private static void onDemonDefeated(ServerLevel level, VerityDemonEntity demon) {
        isMonstrous = false;
        WorldSpawnData data = WorldSpawnData.get(level);
        data.verityKarma = KARMA_MAX;
        data.hasSpawnedDemon = true;
        data.hasSpawnedDemonAngered = true;
        data.setDirty();
        syncKarma(level, data);

        VerityEntity verity = getVerity();
        if (verity != null) {
            verity.setVariant("happy");
            verity.setMonstrous(false);
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(verity,
                    new PlayTtsPayload(verity.getId(), "The darkness... it's gone. Thank you."));
        }
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, demon.getX(), demon.getY() + 1.0, demon.getZ(),
                100, 0.5, 1.0, 0.5, 0.2);
        level.playSound(null, demon.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.NEUTRAL, 1.0F, 1.0F);
        if (!VerityConfig.IMMERSIVE_MODE.get()) {
            level.getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("<" + VerityConfig.VERITY_CUSTOM_NAME.get()
                            + "> The darkness... it's gone. Thank you."), false);
        }
    }

    /** The flashlight is a quest item: never drop it on death. */
    @SubscribeEvent
    public static void onPlayerDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Player) || event.getEntity().level().isClientSide()) {
            return;
        }
        Iterator<ItemEntity> iterator = event.getDrops().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getItem().is(ModItems.FLASHLIGHT.get())) {
                iterator.remove();
            }
        }
    }

    /** A despawned Verity item flies back to the nearest player. */
    @SubscribeEvent
    public static void onItemExpire(ItemExpireEvent event) {
        if (!event.getEntity().getItem().is(ModItems.VERITY_ITEM.get())
                || !(event.getEntity().level() instanceof ServerLevel level)) {
            return;
        }
        Player nearest = level.getNearestPlayer(event.getEntity(), 256.0);
        if (nearest == null) {
            return;
        }
        nearest.getInventory().add(new ItemStack(ModItems.VERITY_ITEM.get()));
        level.playSound(null, nearest.blockPosition(), SoundEvents.GHAST_HURT, SoundSource.PLAYERS, 1.0F, 1.0F);
        nearest.sendSystemMessage(Component.translatable("verity.msg.despawn_chat",
                VerityConfig.VERITY_CUSTOM_NAME.get()));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(nearest,
                new PlayTtsPayload(nearest.getId(), "Ayo chat why u lettin me despawn like that"));
    }

    // --------------------------------------------------------------------- items

    /** Sneak + right click with the Verity item throws the ball. */
    @SubscribeEvent
    public static void onThrowVerity(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Player player = event.getEntity();
        ItemStack stack = player.getItemInHand(event.getHand());
        if (!player.isCrouching() || !stack.is(ModItems.VERITY_ITEM.get())) {
            return;
        }
        String variant = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString("VerityVariant");
        if (variant.isEmpty()) {
            variant = VerityEntity.VARIANT_DEFAULT;
        }
        stack.shrink(1);
        VerityEntity verity = ModEntities.VERITY_ENTITY.get().create(player.level());
        if (verity == null) {
            return;
        }
        verity.moveTo(player.blockPosition().offset(0, 1, 0), 0.0F, 0.0F);
        verity.setVariant(variant);
        verity.getPersistentData().putBoolean("WasThrown", true);
        verity.setOwnerUUID(player.getUUID());
        player.level().addFreshEntity(verity);
        setVerity(verity);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(verity,
                new PlayTtsPayload(verity.getId(), "AAAAAAAAHHH"));
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP,
                SoundSource.PLAYERS, 1.0F, 1.0F);
        Vec3 launch = player.getLookAngle().normalize().scale(1.5);
        verity.setDeltaMovement(launch);
        verity.hurtMarked = true;
    }

    /** Right click with the flashlight toggles it. */
    @SubscribeEvent
    public static void onFlashlightToggle(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!stack.is(ModItems.FLASHLIGHT.get())) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getLevel().isClientSide()) {
            return;
        }
        Player player = event.getEntity();
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        boolean on = !tag.getBoolean("FlashlightOn");
        tag.putBoolean("FlashlightOn", on);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        player.level().playSound(null, player.blockPosition(),
                on ? SoundEvents.BAMBOO_WOOD_BUTTON_CLICK_ON : SoundEvents.BAMBOO_WOOD_BUTTON_CLICK_OFF,
                SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    /** Right click a block with the Verity item places it. */
    @SubscribeEvent
    public static void onPlaceVerity(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        ItemStack stack = player.getItemInHand(event.getHand());
        if (stack.getItem() != ModItems.VERITY_ITEM.get()) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        if (event.getLevel().isClientSide()) {
            return;
        }
        Direction face = event.getFace();
        BlockPos spawnPos = face != null ? event.getPos().relative(face) : event.getPos().above();
        ServerLevel level = (ServerLevel) event.getLevel();
        if (!level.getBlockState(spawnPos).isAir()) {
            return;
        }
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String variant = tag.getString("VerityVariant");
        player.swing(event.getHand());
        stack.shrink(1);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP,
                SoundSource.BLOCKS, 1.0F, 0.8F);
        VerityEntity verity = ModEntities.VERITY_ENTITY.get().spawn(level, spawnPos, MobSpawnType.MOB_SUMMONED);
        if (verity == null) {
            return;
        }
        verity.setVariant(variant);
        verity.getPersistentData().putBoolean("WasThrown", false);
        if (tag.contains("VerityName")) {
            verity.setCustomName(Component.literal(tag.getString("VerityName")));
            verity.setCustomNameVisible(true);
        }
        setVerity(verity);
    }

    // ------------------------------------------------------------- entity spawn

    /**
     * Keeps the "current Verity" pointer fresh and implements the two kill switches.
     *
     * <p>Kills are gated on the story state on purpose: an ungated version deleted every
     * cow/sheep/pig/chicken as soon as a chunk was loaded, i.e. before Verity existed.
     * Entities are discarded (not killed) so the player cannot farm free drops.
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity.getType() == ModEntities.VERITY_ENTITY.get()) {
            setVerity((VerityEntity) entity);
            return;
        }
        if (!hasSpawned || !VerityConfig.KILL_ENTITIES.get()) {
            return;
        }
        if (entity instanceof TamableAnimal tamable && tamable.isTame()) {
            return;
        }
        if (entity instanceof Villager villager) {
            if (isHostile() && VerityConfig.KILL_VILLAGERS.get()) {
                villager.discard();
            }
            return;
        }
        boolean wildlife = entity instanceof Cow || entity instanceof Sheep
                || entity instanceof Pig || entity instanceof Chicken;
        if (wildlife && VerityConfig.KILL_WILDLIFE.get() && RandomSource.create().nextBoolean()) {
            entity.discard();
        }
    }

    // ------------------------------------------------------------ interactions

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getTarget().level().isClientSide()) {
            return;
        }
        Player player = event.getEntity();
        if (event.getTarget() instanceof VerityEntity verity) {
            handleVerityPickup(event, player, verity);
        } else if (event.getTarget() instanceof BoxEntity box) {
            handleBoxOpen(event, player, box);
        }
    }

    /** Empty-handed right click picks Verity back up into the inventory. */
    private static void handleVerityPickup(PlayerInteractEvent.EntityInteract event, Player player,
            VerityEntity verity) {
        if (!player.getMainHandItem().isEmpty()) {
            return;
        }
        if (verity.isTalking()) {
            player.sendSystemMessage(Component.translatable("verity.msg.while_talking"));
            player.level().playSound(null, player.blockPosition(), SoundEvents.VILLAGER_NO,
                    SoundSource.PLAYERS, 1.0F, 0.9F);
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        stopFavoriteSong(verity);
        player.addItem(createVerityItem(verity));
        verity.discard();
        setVerity(null);
        verity.level().playSound(null, verity.blockPosition(), SoundEvents.ITEM_PICKUP,
                SoundSource.BLOCKS, 1.0F, 1.0F);
    }

    /** Any client playing the disc has to be told to stop when Verity is picked up. */
    private static void stopFavoriteSong(VerityEntity verity) {
        MinecraftServer server = verity.getServer();
        if (server == null) {
            return;
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Verity.MOD_ID, "verity_disc");
        server.getPlayerList().broadcastAll(new ClientboundStopSoundPacket(id, SoundSource.VOICE));
    }

    /** Opening the box drops Verity out of it after a short, scripted sequence. */
    private static void handleBoxOpen(PlayerInteractEvent.EntityInteract event, Player player, BoxEntity box) {
        if (box.getEntityData().get(BoxEntity.HAS_CLICKED)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        box.triggerOpen((ServerPlayer) player);
        player.swing(event.getHand());
        box.getEntityData().set(BoxEntity.HAS_CLICKED, true);
        player.level().playSound(null, box.blockPosition(), ModSounds.BOX_CLICK.get(),
                SoundSource.BLOCKS, 0.7F, 1.0F);
        ServerLevel level = (ServerLevel) event.getLevel();

        schedule(() -> {
            VerityEntity verity = ModEntities.VERITY_ENTITY.get()
                    .spawn(level, box.blockPosition(), MobSpawnType.MOB_SUMMONED);
            if (verity != null) {
                setVerity(verity);
                verity.variantArea(box.getX(), box.getY(), box.getZ(), 0.0F, 0.0F);
                verity.triggerBoxDrop();
                verity.getPersistentData().putBoolean("WasThrown", false);
                level.sendParticles(ParticleTypes.CLOUD, box.getX(), box.getY() + 1.0, box.getZ(),
                        20, 0.25, 0.25, 0.25, 0.02);
                playImpact(verity, ModSounds.IMPACT_1.get(), 15);
                playImpact(verity, ModSounds.IMPACT_0.get(), 35);
                playImpact(verity, ModSounds.IMPACT_2.get(), 50);
            }
            level.playSound(null, box.blockPosition(), ModSounds.BOX_OPEN.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
            box.discard();
        }, 40);
    }

    /** Schedules one of the "ball lands" impact sounds relative to the box opening. */
    private static void playImpact(VerityEntity verity, SoundEvent sound, int delayTicks) {
        schedule(() -> {
            if (!verity.isRemoved()) {
                verity.level().playSound(null, verity.blockPosition(), sound,
                        SoundSource.BLOCKS, 1.0F, 1.0F);
            }
        }, delayTicks);
    }

    // -------------------------------------------------------------------- ticks

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        runScheduledTasks();
        tickLoneliness();
        tickIdleChat();
        tickDayAdvancement(event.getServer());
    }

    /**
     * Awards the "three days" milestone once per day change.
     *
     * <p>The trigger existed but no code path ever fired it, so the advancement
     * ({@code verity:verity/threedays}) could never be obtained.
     */
    private static void tickDayAdvancement(MinecraftServer server) {
        long day = server.overworld().getDayTime() / 24000L;
        if (day == lastCheckedDay) {
            return;
        }
        lastCheckedDay = day;
        if (day < 3L) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ModTriggers.THREE_DAYS_TRIGGER.get().trigger(player);
        }
    }

    private static void runScheduledTasks() {
        synchronized (PENDING_TASKS) {
            if (!PENDING_TASKS.isEmpty()) {
                ACTIVE_TASKS.addAll(PENDING_TASKS);
                PENDING_TASKS.clear();
            }
        }
        Iterator<ScheduledTask> iterator = ACTIVE_TASKS.iterator();
        while (iterator.hasNext()) {
            ScheduledTask task = iterator.next();
            if (--task.ticksRemaining > 0) {
                continue;
            }
            try {
                task.task.run();
            } catch (Exception e) {
                // A failing scheduled task must not take the whole server tick down.
                Verity.LOGGER.error("Scheduled Verity task failed", e);
            }
            iterator.remove();
        }
    }

    /** Complains (and slowly loses karma) when nobody is around for a while. */
    private static void tickLoneliness() {
        VerityEntity verity = getVerity();
        if (verity == null) {
            return;
        }
        if (lonelinessTimer > 0) {
            --lonelinessTimer;
            return;
        }
        lonelinessTimer = 20;
        ServerLevel level = (ServerLevel) verity.level();
        if (level.getNearestPlayer(verity, 32.0) != null) {
            lonelinessTimer = 3000;
            return;
        }
        updateAndSyncKarma(level, -1.0F);
        if (verity.isRemoved()) {
            return;
        }
        verity.setVariant("serious_1");
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(verity,
                new PlayTtsPayload(verity.getId(), "I'm alone... where did you go?"));
        if (!VerityConfig.IMMERSIVE_MODE.get()) {
            verity.getServer().getPlayerList().broadcastSystemMessage(
                    Component.translatable("verity.msg.alone", VerityConfig.VERITY_CUSTOM_NAME.get()), false);
        }
    }

    /** Random small talk while the player is nearby and Verity is not busy. */
    private static void tickIdleChat() {
        VerityEntity verity = getVerity();
        if (!hasSpawned || verity == null) {
            idleChatTimer = 3600;
            return;
        }
        if (idleChatTimer > 0) {
            if (!verity.isOnFire()) {
                --idleChatTimer;
            }
            return;
        }
        idleChatTimer = 2400 + RandomSource.create().nextInt(2400);
        ServerLevel level = (ServerLevel) verity.level();
        if (level.getNearestPlayer(verity, 32.0) instanceof ServerPlayer player && !verity.isTalking()) {
            verity.startTalking(80);
            AiManager.queryAI(verity, "<SYSTEM> You are bored and deciding to start a conversation with the "
                    + "player out of the blue. Comment on the current environment, ask the player a question, "
                    + "or say something random fitting your current personality and current day.", player);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Finds dry land near {@code center}, at least 3 blocks away, preferring the closest spot. */
    private static BlockPos findNearestLand(ServerLevel level, BlockPos center) {
        int radius = 15;
        BlockPos best = null;
        double shortest = Double.MAX_VALUE;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                BlockPos column = center.offset(x, 0, z);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
                BlockState ground = level.getBlockState(top.below());
                if (!ground.getFluidState().isEmpty()) {
                    continue;
                }
                double dist = center.distSqr((Vec3i) top);
                if (dist <= 3.0 || dist >= shortest) {
                    continue;
                }
                shortest = dist;
                best = top;
            }
        }
        return best != null ? best
                : level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.offset(3, 0, 3));
    }

    /** Sends a (possibly trimmed) Verity line to the chat, honoring immersive mode. */
    public static void send(ServerPlayer player, Component message) {
        ModTriggers.TALK_TRIGGER.get().trigger(player);
        if (VerityConfig.IMMERSIVE_MODE.get()) {
            return;
        }
        String text = message.getString();
        if (text.length() > 1500) {
            text = text.substring(0, 1500) + "...";
        }
        player.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal("<" + VerityConfig.VERITY_CUSTOM_NAME.get() + "> ")
                        .append(Component.literal(text)), false);
    }

    public static void send(ServerPlayer player, String message) {
        send(player, Component.literal(message));
    }

    private static final class ScheduledTask {
        private final Runnable task;
        private int ticksRemaining;

        private ScheduledTask(Runnable task, int ticksRemaining) {
            this.task = task;
            this.ticksRemaining = ticksRemaining;
        }
    }
}
