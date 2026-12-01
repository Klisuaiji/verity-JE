package varmite.verity.environment.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import varmite.verity.Verity;

/**
 * Block registration.
 *
 * <p>{@code flashlight_light} is an invisible, non-colliding light source that the
 * server places in front of every player holding a lit flashlight (see
 * {@link varmite.verity.event.FlashlightServerLogic}). It is not obtainable as an item
 * and has no block state properties.
 */
public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(Registries.BLOCK, Verity.MOD_ID);

    public static final DeferredHolder<Block, Block> FLASHLIGHT_LIGHT =
            BLOCKS.register("flashlight_light", FlashlightLightBlock::new);

    private ModBlocks() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
    }
}
