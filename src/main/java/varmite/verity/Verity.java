package varmite.verity;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import varmite.verity.client.ClientConfigIntegration;
import varmite.verity.entity.ModEntities;
import varmite.verity.environment.block.ModBlocks;
import varmite.verity.environment.items.ModCreativeModeTabs;
import varmite.verity.environment.items.ModItems;
import varmite.verity.environment.sounds.ModSounds;
import varmite.verity.event.ModBusCommonSetup;
import varmite.verity.event.ModEvents;
import varmite.verity.triggers.ModTriggers;

/**
 * Mod entry point for <strong>Verity JE</strong>.
 *
 * <p>Registration is deliberately kept in one place so the loading order is obvious:
 * config → registries → game-bus events. Everything gameplay-related lives in
 * {@link ModEvents}; everything that needs a client-only class lives in the
 * {@code varmite.verity.client} package and is only touched after a dist check.
 */
@Mod(Verity.MOD_ID)
public class Verity {
    /** Mod id, also the resource namespace used by every JSON/asset in this project. */
    public static final String MOD_ID = "verity";

    public static final Logger LOGGER = LogUtils.getLogger();

    public Verity(IEventBus modEventBus, ModContainer modContainer) {
        // The spec is registered as COMMON on purpose: the dedicated server reads
        // dayCount / karma / kill switches / AI settings while ticking, so a CLIENT
        // config (only loaded in a client JVM) would throw as soon as a server-side
        // handler touched a value.
        modContainer.registerConfig(ModConfig.Type.COMMON, VerityConfig.SPEC);

        // In-game config screen (YetAnotherConfigLib). Kept behind an explicit dist check
        // *and* inside a client-only class: touching IConfigScreenFactory here would link
        // the client-only Screen type while the mod is constructed on a dedicated server.
        if (FMLEnvironment.dist.isClient()) {
            ClientConfigIntegration.register(modContainer);
        }

        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(ModBusCommonSetup::registerAttributes);

        ModCreativeModeTabs.register(modEventBus);
        ModEntities.register(modEventBus);
        ModItems.register(modEventBus);
        ModSounds.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModTriggers.register(modEventBus);

        NeoForge.EVENT_BUS.register(ModEvents.class);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Reserved hook: runs after registries are frozen, before any world loads.
    }
}
