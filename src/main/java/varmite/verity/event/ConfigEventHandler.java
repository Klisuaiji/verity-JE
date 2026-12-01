package varmite.verity.event;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import varmite.verity.Verity;
import varmite.verity.VerityConfig;

/**
 * Re-bakes client render state after the config is edited in-game.
 *
 * <p>Client-only on purpose: this handler touches {@code Minecraft}, which does not exist
 * on a dedicated server. The mod config is COMMON, so the event also fires server-side.
 */
@EventBusSubscriber(modid = Verity.MOD_ID, value = Dist.CLIENT)
public final class ConfigEventHandler {
    private ConfigEventHandler() {
    }

    @SubscribeEvent
    public static void onConfigReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() != VerityConfig.SPEC) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // The colour hue and the true-darkness lightmap are baked into render state,
        // so every chunk section and render type has to be rebuilt.
        minecraft.execute(() -> {
            if (minecraft.levelRenderer != null) {
                minecraft.levelRenderer.allChanged();
            }
        });
        Verity.LOGGER.debug("Verity config reloaded; client render state invalidated");
    }
}
