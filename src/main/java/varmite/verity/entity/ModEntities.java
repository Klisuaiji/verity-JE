package varmite.verity.entity;

import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import varmite.verity.Verity;
import varmite.verity.entity.demon.VerityDemonEntity;
import varmite.verity.entity.verity.VerityEntity;
import varmite.verity.entity.veritybox.BoxEntity;

/**
 * Entity type registration.
 *
 * <p>All three entities are {@link MobCategory#MISC}: they are spawned by the mod itself
 * and must never be picked up by the biome spawner.
 *
 * <p>Note on sizes: {@link VerityDemonEntity} overrides
 * {@link net.minecraft.world.entity.Entity#getDefaultDimensions} to change shape while
 * crawling, so the {@code sized(...)} value here is only the spawn/placement size.
 */
public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(BuiltInRegistries.ENTITY_TYPE, Verity.MOD_ID);

    public static final Supplier<EntityType<VerityEntity>> VERITY_ENTITY = ENTITY_TYPES.register("verity",
            () -> EntityType.Builder.of(VerityEntity::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F)
                    .clientTrackingRange(8)
                    .build("verity"));

    public static final Supplier<EntityType<BoxEntity>> BOX_ENTITY = ENTITY_TYPES.register("box",
            () -> EntityType.Builder.of(BoxEntity::new, MobCategory.MISC)
                    .sized(1.0F, 1.0F)
                    .fireImmune()
                    .immuneTo(Blocks.POWDER_SNOW)
                    .build("box"));

    public static final Supplier<EntityType<VerityDemonEntity>> VERITY_DEMON_ENTITY = ENTITY_TYPES.register(
            "verity_demon",
            () -> EntityType.Builder.of(VerityDemonEntity::new, MobCategory.MISC)
                    .sized(1.2F, 3.0F)
                    .clientTrackingRange(16)
                    .build("verity_demon"));

    private ModEntities() {
    }

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
    }
}
