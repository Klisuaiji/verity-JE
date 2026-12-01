package varmite.verity.entity.verity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import varmite.verity.VerityConfig;
import varmite.verity.entity.ModEntities;
import varmite.verity.entity.demon.VerityDemonEntity;
import varmite.verity.entity.llm.AiManager;
import varmite.verity.entity.verity.rendering.VerityEntityTexture;
import varmite.verity.entity.veritybox.BoxEntity;
import varmite.verity.environment.sounds.ModSounds;
import varmite.verity.triggers.ModTriggers;
import varmite.verity.event.ModEvents;
import varmite.verity.event.WorldSpawnData;
import varmite.verity.network.PlayTtsPayload;

/**
 * Verity — the companion the whole mod is built around.
 *
 * <p>Despite extending {@link PathfinderMob} the entity is a <em>ball</em>: it is thrown,
 * bounces off walls, flattens when it hits the ground and rolls while moving. All of that
 * is done through raw delta movements, not path finding, so the goal selector only
 * contains the "follow the owner" behaviour and a look-around goal.
 *
 * <p>Progression lives in this class: after {@code dayCount} days (and unless the karma is
 * perfect) the companion spawns {@link VerityDemonEntity} next to the player and switches
 * the world to night. While that demon exists, {@link #isMonstrous()} is true and the UI
 * switches to the "one word" horror mode.
 */
public class VerityEntity extends PathfinderMob {
    /** All appearance variants that exist as {@code textures/entity/<name>.png}. */
    public static final List<String> VALID_VARIANTS = List.of(
            "crazy_talking", "happy", "happy_sleep", "happy_talking", "hurt", "neutral", "noface",
            "serious_1", "serious_2", "serious_3", "serious_talking", "evil", "evil_talking",
            "smiling_evil", "crazy", "neutral_talking");
    /** Variant used whenever an unknown one is requested. */
    public static final String VARIANT_DEFAULT = "happy";

    private static final EntityDataAccessor<String> TEXTURE_PATH =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.STRING);
    /** Synced so every client animates the mouth while Verity speaks. */
    public static final EntityDataAccessor<Boolean> IS_TALKING =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> TALK_FRAME =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.INT);
    /** Incremented to make all clients play the "drop out of the box" animation. */
    public static final EntityDataAccessor<Integer> BOUNCE_START_TICK =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.INT);
    public static final EntityDataAccessor<Optional<UUID>> OWNER_UUID =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    public static final EntityDataAccessor<Boolean> IS_MONSTROUS =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.BOOLEAN);
    public static final EntityDataAccessor<Integer> APOLOGY_COUNT =
            SynchedEntityData.defineId(VerityEntity.class, EntityDataSerializers.INT);

    /** Chunk kept loaded while Verity is in the world, so it never falls into unloaded space. */
    private ChunkPos lastForcedChunk;
    /** Set while the AI turn for this entity is in flight (prevents overlapping queries). */
    private volatile boolean isAiProcessing;
    /** Throttles the "a block landed on me" reaction. */
    private int lastTriggerTick = -100;
    private final List<UUID> playersWhoLooked = new ArrayList<>();
    /** Ticks left in the "begging" phase of the demon transformation. */
    public int pleadingTimer = -1;
    private int talkTicks;
    private int talkEndTick = -1;
    private int animationTicks = 140;
    private boolean hasTriggeredDay2;

    // client-only animation state, written in tick() and read by the renderer
    public int clientAnimationTicks = -1;
    public int clientIntroTicks;
    public int clientIntroDelay;
    public volatile boolean clientIsTalking;
    public float clientRollAngle;
    public float clientRollAngleO;

    public VerityEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.noCulling = true;
        this.setPersistenceRequired();
    }

    @Override
    public boolean isPushable() {
        return true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(TEXTURE_PATH, "verity:textures/entity/happy.png");
        builder.define(IS_TALKING, false);
        builder.define(TALK_FRAME, 0);
        builder.define(BOUNCE_START_TICK, -1000);
        builder.define(OWNER_UUID, Optional.empty());
        builder.define(IS_MONSTROUS, false);
        builder.define(APOLOGY_COUNT, 0);
    }

    public Optional<UUID> getOwnerUUID() {
        return this.entityData.get(OWNER_UUID);
    }

    public void setOwnerUUID(@Nullable UUID uuid) {
        this.entityData.set(OWNER_UUID, Optional.ofNullable(uuid));
    }

    /** The player who was closest when Verity spawned becomes the owner. */
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
            MobSpawnType reason, @Nullable SpawnGroupData spawnData) {
        Player closest = this.nearestPlayer(10.0);
        if (closest != null) {
            this.setOwnerUUID(closest.getUUID());
        }
        return super.finalizeSpawn(level, difficulty, reason, spawnData);
    }

    /** Plays the "dropped out of the box" bounce and resets the world karma to neutral. */
    public void triggerBoxDrop() {
        if (this.level().isClientSide()) {
            return;
        }
        if (this.getServer() != null) {
            ServerLevel level = (ServerLevel) this.level();
            this.getServer().execute(() -> ModEvents.setAndSyncKarma(level, 10.0F));
        }
        this.setVariant("hurt");
        this.animationTicks = 0;
        this.entityData.set(BOUNCE_START_TICK, 1);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (this.level().isClientSide() && BOUNCE_START_TICK.equals(key)
                && this.entityData.get(BOUNCE_START_TICK) > 0) {
            this.clientAnimationTicks = 50;
        }
    }

    /**
     * Verity never takes fall damage. Instead the ball bounces, complains and changes its
     * expression — that is why {@code super.causeFallDamage} is deliberately not called.
     */
    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        if (!this.level().isClientSide() && fallDistance > 0.75F) {
            ModEvents.schedule(() -> {
                if (this.isRemoved()) {
                    return;
                }
                double bounce = Math.min(Math.sqrt(fallDistance) * 0.22, 0.7);
                this.setDeltaMovement(this.getDeltaMovement().x, bounce, this.getDeltaMovement().z);
                this.hasImpulse = true;
                this.setVariant("hurt");
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(this,
                        new PlayTtsPayload(this.getId(), "Ouch"));
                this.playImpactSound();
            }, 1);
            ModEvents.schedule(() -> {
                if (!this.isRemoved()) {
                    this.setVariant("happy");
                }
            }, 20);
        }
        this.resetFallDistance();
        return false;
    }

    /** One of the three "ball hits something" samples. */
    private void playImpactSound() {
        SoundEvent sound = switch (this.random.nextInt(3)) {
            case 0 -> ModSounds.IMPACT_0.get();
            case 1 -> ModSounds.IMPACT_1.get();
            default -> ModSounds.IMPACT_2.get();
        };
        this.playSound(sound, 1.0F, 1.0F);
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(1, new FollowOwnerGoal(this, 1.25D, 3.0F, 12.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    @Override
    public void tick() {
        Vec3 motionBeforeCollision = this.getDeltaMovement();
        super.tick();
        if (this.level().isClientSide()) {
            this.tickClientAnimation();
        } else {
            this.tickServer();
        }
        this.tickTalking();
        this.tickCollisionBounce(motionBeforeCollision);
    }

    /** Client-side squash/stretch, roll angle and the "hello" wave after the box opens. */
    private void tickClientAnimation() {
        this.clientRollAngleO = this.clientRollAngle;
        double dx = this.getX() - this.xo;
        double dz = this.getZ() - this.zo;
        double distanceMoved = Math.sqrt(dx * dx + dz * dz);
        if (distanceMoved > 0.005) {
            this.clientRollAngle += (float) (distanceMoved * 150.0);
        }
        if (this.clientAnimationTicks > 0) {
            --this.clientAnimationTicks;
        } else if (this.clientAnimationTicks == 0) {
            this.clientAnimationTicks = -1;
            this.setVariant("happy");
            this.clientIntroDelay = 10;
        }
        if (this.clientIntroDelay > 0) {
            --this.clientIntroDelay;
            if (this.clientIntroDelay == 0) {
                this.level().playLocalSound(this.getX(), this.getY(), this.getZ(),
                        ModSounds.INTRODUCTION.get(), this.getSoundSource(), 1.0F, 1.0F, false);
                this.clientIntroTicks = 90;
            }
        }
        if (this.clientIntroTicks > 0) {
            --this.clientIntroTicks;
        }
    }

    /** Server-side progression: chunk pinning, demon transformation, day-two event. */
    private void tickServer() {
        ServerLevel level = (ServerLevel) this.level();
        long currentDay = level.getDayTime() / 24000L;
        WorldSpawnData data = WorldSpawnData.get(level);

        // A falling block on Verity's head is a "poke": it reacts and drops the block.
        BlockState state = level.getBlockState(this.blockPosition());
        if (state.getBlock() instanceof FallingBlock
                && level.removeBlock(this.blockPosition(), false)
                && this.tickCount - this.lastTriggerTick > 100) {
            this.lastTriggerTick = this.tickCount;
            AiManager.queryAI(this, "<SYSTEM> The player just dropped a block on verity during this turn. "
                    + "React with very short, angry sentences.", null);
        }

        this.pinCurrentChunk(level);

        if (this.isMonstrous()) {
            this.tickPleading(level);
        }

        // Regular transformation: after dayCount days the companion gives up its facade.
        if (currentDay >= VerityConfig.DAY_COUNT.get()
                && data.verityKarma < ModEvents.KARMA_MAX
                && !data.hasSpawnedDemon
                && !this.isRemoved()) {
            Player nearest = this.nearestPlayer(64.0);
            if (nearest != null && this.transformIntoDemon(nearest)) {
                this.setVariant("noface");
                data.hasSpawnedDemon = true;
                data.setDirty();
            }
        }

        // Contract transformation: the player asked (through the AI) to become the demon.
        if (ModEvents.transformFollowingDay
                && currentDay >= ModEvents.timeWillSpawn
                && !data.hasSpawnedDemonAngered
                && !this.isRemoved()) {
            Player nearest = this.nearestPlayer(64.0);
            if (nearest != null && this.transformIntoDemon(nearest)) {
                this.setVariant("noface");
                data.hasSpawnedDemonAngered = true;
                data.setDirty();
            }
        }

        if (this.animationTicks < 60) {
            ++this.animationTicks;
            if (this.animationTicks == 50) {
                this.setVariant("happy");
            }
        }

        this.tickDayTwoEvent(level, currentDay);
    }

    /** Keeps the chunk under Verity force-loaded so it cannot be unloaded mid-bounce. */
    private void pinCurrentChunk(ServerLevel level) {
        ChunkPos currentChunk = this.chunkPosition();
        if (this.lastForcedChunk != null && this.lastForcedChunk.equals(currentChunk)) {
            return;
        }
        if (this.lastForcedChunk != null) {
            level.setChunkForced(this.lastForcedChunk.x, this.lastForcedChunk.z, false);
        }
        level.setChunkForced(currentChunk.x, currentChunk.z, true);
        this.lastForcedChunk = currentChunk;
    }

    /** While pleading, Verity tracks who looked at it (used by the horror dialogue). */
    private void tickPleading(ServerLevel level) {
        if (this.pleadingTimer > 0) {
            --this.pleadingTimer;
        } else if (this.pleadingTimer == 0) {
            this.setMonstrous(false);
            this.setApologyCount(0);
            this.clearPlayersWhoLooked();
            this.setVariant("evil");
            this.pleadingTimer = -1;
        }
        for (Player player : level.getEntities(EntityTypeTest.forClass(Player.class),
                this.getBoundingBox().inflate(10.0), e -> true)) {
            if (this.isPlayerLookingAtMe(player)) {
                this.addPlayerWhoLooked(player.getUUID());
            }
        }
    }

    /**
     * Halfway to the transformation the world "notices": every loaded mob inside a small
     * radius is removed. This used to walk {@code level.getAllEntities()} and switch off
     * mob spawning for the whole save, which emptied the entire world and could not be
     * undone. It is now a local, config-gated clear.
     */
    private void tickDayTwoEvent(ServerLevel level, long currentDay) {
        if (this.tickCount % 40 != 0 || this.hasTriggeredDay2
                || currentDay < VerityConfig.DAY_COUNT.get() / 2L
                || !VerityConfig.CLEAR_PEACEFUL_MOBS.get()) {
            return;
        }
        this.hasTriggeredDay2 = true;
        List<Entity> toRemove = new ArrayList<>();
        AABB area = this.getBoundingBox().inflate(64.0);
        for (Entity entity : level.getEntitiesOfClass(LivingEntity.class, area, e -> true)) {
            if (entity instanceof Player || entity instanceof VerityEntity
                    || entity instanceof BoxEntity || entity instanceof VerityDemonEntity
                    || entity instanceof TamableAnimal) {
                continue;
            }
            toRemove.add(entity);
        }
        for (Entity entity : toRemove) {
            entity.discard();
            level.sendParticles(ParticleTypes.LARGE_SMOKE, entity.getX(), entity.getY() + 0.5, entity.getZ(),
                    8, 0.2, 0.2, 0.2, 0.01);
        }
        for (ServerPlayer player : level.getEntities(EntityTypeTest.forClass(ServerPlayer.class),
                area, e -> true)) {
            ModTriggers.BAD_DAY_TRIGGER.get().trigger(player);
        }
    }

    /** A fast-moving ball bounces off walls instead of grinding to a halt. */
    private void tickCollisionBounce(Vec3 motionBeforeCollision) {
        if (this.horizontalCollision) {
            double dx = this.getDeltaMovement().x;
            double dz = this.getDeltaMovement().z;
            boolean bounced = false;
            if (Math.abs(motionBeforeCollision.x) > 0.1 && Math.abs(dx) < 0.02) {
                dx = -motionBeforeCollision.x * 0.6;
                bounced = true;
            }
            if (Math.abs(motionBeforeCollision.z) > 0.1 && Math.abs(dz) < 0.02) {
                dz = -motionBeforeCollision.z * 0.6;
                bounced = true;
            }
            if (bounced) {
                this.setDeltaMovement(dx, this.getDeltaMovement().y, dz);
                this.hasImpulse = true;
                this.setVariant("hurt");
                this.playImpactSound();
            }
        }
        // The void is not a valid place for a companion; hold it at the world floor.
        if (this.blockPosition().getY() <= -63) {
            this.setDeltaMovement(0.0, 0.0, 0.0);
            this.hasImpulse = true;
        }
        if (this.entityData.get(BOUNCE_START_TICK) > 0 && this.tickCount > 100) {
            this.entityData.set(BOUNCE_START_TICK, -1000);
        }
    }

    private void tickTalking() {
        this.talkTicks = this.isTalking() ? this.talkTicks + 1 : 0;
        if (this.isTalking() && this.talkEndTick > 0 && this.tickCount >= this.talkEndTick) {
            this.stopTalking();
        }
    }

    @Override
    public void onRemovedFromLevel() {
        if (!this.level().isClientSide() && this.lastForcedChunk != null) {
            ((ServerLevel) this.level()).setChunkForced(this.lastForcedChunk.x, this.lastForcedChunk.z, false);
            this.lastForcedChunk = null;
        }
        super.onRemovedFromLevel();
    }

    @Override
    public boolean isPersistenceRequired() {
        return true;
    }

    /**
     * Spawns the demon next to the player, turns the world to night and starts the begging
     * phase. Returns false when the spawn could not happen (peaceful, demon already alive,
     * no valid position), which leaves the caller's flags untouched.
     */
    private boolean transformIntoDemon(Player player) {
        if (player.level().getDifficulty() == Difficulty.PEACEFUL) {
            return false;
        }
        ServerLevel level = (ServerLevel) this.level();
        if (!level.getEntitiesOfClass(VerityDemonEntity.class, player.getBoundingBox().inflate(256.0),
                e -> true).isEmpty()) {
            return false;
        }
        ModEvents.transformFollowingDay = false;
        ModEvents.timeWillSpawn = 0L;
        BlockPos spawnPos = this.findDemonSpawnPos(level, player.blockPosition());
        Entity demon = ModEntities.VERITY_DEMON_ENTITY.get().spawn(level, spawnPos, MobSpawnType.CONVERSION);
        if (demon == null) {
            return false;
        }
        this.setMonstrous(true);
        this.setApologyCount(0);
        this.clearPlayersWhoLooked();
        this.pleadingTimer = 6000;
        player.sendSystemMessage(Component.translatable("verity.msg.face_blank"));
        this.faceEntityAt(demon, player.getEyePosition());
        long currentDay = level.getDayTime() / 24000L;
        level.setDayTime(currentDay * 24000L + 18000L);
        level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1.0F, 0.5F);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 1.0,
                this.getZ(), 30, 0.5, 0.5, 0.5, 0.05);
        if (VerityConfig.CLEAR_PEACEFUL_MOBS.get()) {
            this.clearPeacefulMobs(level, player.blockPosition());
        }
        ModEvents.isMonstrous = true;
        return true;
    }

    /** Removes passive mobs around the player so the first demon encounter feels empty. */
    private void clearPeacefulMobs(ServerLevel level, BlockPos center) {
        AABB area = new AABB(center).inflate(48.0);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area,
                e -> !(e instanceof Player) && !(e instanceof TamableAnimal))) {
            entity.discard();
        }
    }

    /**
     * Picks a spot 16..32 blocks away from the player: on the surface when the player is
     * above ground, in a cave otherwise. Falls back to a position near Verity itself.
     */
    private BlockPos findDemonSpawnPos(ServerLevel level, BlockPos playerPos) {
        boolean aboveGround = level.canSeeSky(playerPos)
                || playerPos.getY() >= level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, playerPos).getY() - 2;
        BlockPos verityPos = this.blockPosition();
        for (int attempt = 0; attempt < 40; attempt++) {
            int offsetX = (this.random.nextBoolean() ? 1 : -1) * (this.random.nextInt(16) + 16);
            int offsetZ = (this.random.nextBoolean() ? 1 : -1) * (this.random.nextInt(16) + 16);
            BlockPos candidate = playerPos.offset(offsetX, 0, offsetZ);
            if (candidate.distSqr(verityPos) < 256.0) {
                continue;
            }
            if (aboveGround) {
                BlockPos surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, candidate);
                if (level.getBlockState(surface.below()).isSolidRender(level, surface.below())) {
                    return surface;
                }
                continue;
            }
            for (int dy = -4; dy <= 4; dy++) {
                BlockPos cave = candidate.offset(0, dy, 0);
                if (level.isEmptyBlock(cave) && level.isEmptyBlock(cave.above())
                        && level.getBlockState(cave.below()).isSolidRender(level, cave.below())
                        && !level.canSeeSky(cave)) {
                    return cave;
                }
            }
        }
        BlockPos fallback = verityPos.offset(16, 0, 16);
        return aboveGround
                ? level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fallback)
                : fallback;
    }

    /** Points {@code entity} (yaw + pitch) from its own eye position at {@code target}. */
    private void faceEntityAt(Entity entity, Vec3 target) {
        Vec3 eyes = new Vec3(entity.getX(), entity.getEyeY(), entity.getZ());
        double dx = target.x - eyes.x;
        double dy = target.y - eyes.y;
        double dz = target.z - eyes.z;
        float yaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float pitch = (float) (-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0 / Math.PI)));
        entity.setYRot(yaw);
        entity.setYHeadRot(yaw);
        entity.setXRot(pitch);
        entity.yRotO = yaw;
        entity.xRotO = pitch;
    }

    public void startTalking(int durationTicks) {
        if (this.level().isClientSide()) {
            return;
        }
        this.entityData.set(IS_TALKING, true);
        this.entityData.set(TALK_FRAME, this.random.nextInt(2));
        this.talkTicks = 0;
        this.talkEndTick = durationTicks > 0 ? this.tickCount + durationTicks : -1;
    }

    public void stopTalking() {
        if (this.level().isClientSide()) {
            return;
        }
        this.entityData.set(IS_TALKING, false);
        this.talkTicks = 0;
        this.talkEndTick = -1;
    }

    @Override
    public boolean shouldShowName() {
        return false;
    }

    public boolean isTalking() {
        return this.entityData.get(IS_TALKING);
    }

    public boolean isMonstrous() {
        return this.entityData.get(IS_MONSTROUS);
    }

    public void setMonstrous(boolean monstrous) {
        this.entityData.set(IS_MONSTROUS, monstrous);
        ModEvents.isMonstrous = monstrous;
    }

    public int getApologyCount() {
        return this.entityData.get(APOLOGY_COUNT);
    }

    public void setApologyCount(int count) {
        this.entityData.set(APOLOGY_COUNT, count);
    }

    public void addPlayerWhoLooked(UUID playerUUID) {
        if (!this.playersWhoLooked.contains(playerUUID)) {
            this.playersWhoLooked.add(playerUUID);
        }
    }

    public boolean hasPlayerLooked(UUID playerUUID) {
        return this.playersWhoLooked.contains(playerUUID);
    }

    public void clearPlayersWhoLooked() {
        this.playersWhoLooked.clear();
    }

    /** @return the variant name derived from the texture path ("happy", "evil", ...). */
    public String getVariant() {
        String path = this.getTexturePath();
        String fileName = path.substring(path.lastIndexOf('/') + 1);
        return fileName.endsWith(".png") ? fileName.substring(0, fileName.length() - 4) : fileName;
    }

    /**
     * Resolves the texture to draw, swapping to the {@code *_talking} variant while the
     * mouth is moving. Also pushes the hue/colour pass of the dynamic texture.
     */
    public ResourceLocation getTextureRL() {
        String path = this.getTexturePath();
        boolean visuallyTalking = this.isTalking() || this.clientIsTalking || this.clientIntroTicks > 0;
        ResourceLocation texture;
        if (!visuallyTalking) {
            texture = ResourceLocation.parse(path);
        } else {
            String fileName = path.substring(path.lastIndexOf('/') + 1).replace(".png", "");
            String talking = switch (fileName) {
                case "happy" -> "happy_talking";
                case "crazy" -> "crazy_talking";
                case "evil" -> "evil_talking";
                case "serious_1", "serious_2", "serious_3" -> "serious_talking";
                default -> fileName;
            };
            texture = ResourceLocation.fromNamespaceAndPath("verity", "textures/entity/" + talking + ".png");
        }
        VerityEntityTexture.setBaseTexture(texture);
        VerityEntityTexture.applyHue(VerityConfig.COLOR.get());
        return VerityEntityTexture.id();
    }

    /** Sets the appearance; unknown names fall back to the day-appropriate default. */
    public void setVariant(String variant) {
        if (variant == null) {
            variant = VARIANT_DEFAULT;
        }
        if (variant.endsWith(".png")) {
            variant = variant.substring(0, variant.length() - 4);
        }
        if (!VALID_VARIANTS.contains(variant)) {
            int threshold = Math.max(1, VerityConfig.DAY_COUNT.get() / 2);
            long currentDay = this.level().getDayTime() / 24000L;
            variant = currentDay >= threshold ? "evil" : VARIANT_DEFAULT;
        }
        this.entityData.set(TEXTURE_PATH, "verity:textures/entity/" + variant + ".png");
    }

    public String getTexturePath() {
        return this.entityData.get(TEXTURE_PATH);
    }

    public void setTexturePath(String path) {
        this.entityData.set(TEXTURE_PATH, path);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("TexturePath", this.getTexturePath());
        tag.putBoolean("HasTriggeredDay2", this.hasTriggeredDay2);
        tag.putBoolean("IsMonstrous", this.isMonstrous());
        tag.putInt("ApologyCount", this.getApologyCount());
        tag.putInt("PleadingTimer", this.pleadingTimer);
        this.getOwnerUUID().ifPresent(uuid -> tag.putUUID("Owner", uuid));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        String path = tag.getString("TexturePath");
        if (path.isBlank() || path.contains("null.png")) {
            path = "verity:textures/entity/happy.png";
        }
        this.setTexturePath(path);
        this.hasTriggeredDay2 = tag.getBoolean("HasTriggeredDay2");
        if (tag.hasUUID("Owner")) {
            this.setOwnerUUID(tag.getUUID("Owner"));
        }
        if (tag.contains("IsMonstrous")) {
            this.setMonstrous(tag.getBoolean("IsMonstrous"));
        }
        if (tag.contains("ApologyCount")) {
            this.setApologyCount(tag.getInt("ApologyCount"));
        }
        this.pleadingTimer = tag.getInt("PleadingTimer");
    }

    /** True when {@code player} looks almost straight at Verity from within 20 blocks. */
    public boolean isPlayerLookingAtMe(Player player) {
        Vec3 toVerity = this.getBoundingBox().getCenter().subtract(player.getEyePosition());
        if (toVerity.lengthSqr() < 1.0E-4) {
            return true;
        }
        double dot = player.getViewVector(1.0F).normalize().dot(toVerity.normalize());
        return dot > 0.95 && player.distanceTo(this) < 20.0;
    }

    /**
     * Verity is immune to everything except the few "physical world" damage sources it
     * reacts to (fire, lava, walls, falling blocks). Those are zeroed in
     * {@link ModEvents#onVerityTakeDamage} and turned into dialogue.
     */
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }
        return !source.is(DamageTypes.IN_WALL)
                && !source.is(DamageTypes.FALLING_BLOCK)
                && !source.is(DamageTypes.FALLING_ANVIL)
                && !source.is(DamageTypeTags.IS_FIRE)
                && !source.is(DamageTypes.LAVA)
                && !source.is(DamageTypes.FALL);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    public Iterable<ItemStack> getArmorSlots() {
        return Collections.emptyList();
    }

    @Override
    public ItemStack getItemBySlot(EquipmentSlot slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public HumanoidArm getMainArm() {
        return HumanoidArm.RIGHT;
    }

    @Override
    public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
        // Verity cannot wear anything.
    }

    /** @return the closest player within {@code radius}, or {@code null}. */
    private Player nearestPlayer(double radius) {
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player player : this.level().getEntities(EntityTypeTest.forClass(Player.class),
                this.getBoundingBox().inflate(radius), e -> true)) {
            double dist = player.distanceToSqr(this);
            if (dist < bestDist) {
                bestDist = dist;
                best = player;
            }
        }
        return best;
    }

    /** Teleports Verity to an absolute position (used when it drops out of the box). */
    public void variantArea(double x, double y, double z, float yRot, float xRot) {
        this.moveTo(x, y, z, yRot, xRot);
    }

    /**
     * Follows the owner player while {@link ModEvents#followPlayer} is true.
     *
     * <p>The 1.20.1 class followed "the placer" it was constructed with; the port passed
     * {@code (this, this)} because the owner UUID had not been wired up yet, so the goal
     * navigated to itself every tick. It now resolves the owner UUID instead.
     */
    public static class FollowOwnerGoal extends Goal {
        private final VerityEntity mob;
        private final double speed;
        private final float stopDistance;
        private final float startDistance;
        @Nullable
        private Player owner;

        public FollowOwnerGoal(VerityEntity mob, double speed, float stopDistance, float startDistance) {
            this.mob = mob;
            this.speed = speed;
            this.stopDistance = stopDistance;
            this.startDistance = startDistance;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!ModEvents.followPlayer || this.mob.getOwnerUUID().isEmpty()) {
                return false;
            }
            Player candidate = this.mob.level().getPlayerByUUID(this.mob.getOwnerUUID().get());
            if (candidate == null || !candidate.isAlive() || candidate.isSpectator()) {
                return false;
            }
            if (this.mob.distanceToSqr(candidate) < (double) (this.startDistance * this.startDistance)) {
                return false;
            }
            this.owner = candidate;
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return this.owner != null && this.owner.isAlive()
                    && this.mob.distanceToSqr(this.owner) > (double) (this.stopDistance * this.stopDistance);
        }

        @Override
        public void start() {
            this.mob.getNavigation().moveTo(this.owner, this.speed);
        }

        @Override
        public void stop() {
            this.owner = null;
            this.mob.getNavigation().stop();
        }

        @Override
        public void tick() {
            if (this.owner == null) {
                return;
            }
            this.mob.getLookControl().setLookAt(this.owner, 10.0F, this.mob.getMaxHeadYRot());
            if (this.mob.getNavigation().isDone()) {
                this.mob.getNavigation().moveTo(this.owner, this.speed);
            }
        }
    }
}
