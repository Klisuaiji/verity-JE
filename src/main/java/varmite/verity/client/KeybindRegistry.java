package varmite.verity.client;
import net.neoforged.fml.common.EventBusSubscriber;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;

@EventBusSubscriber(modid="verity", value={Dist.CLIENT})
public class KeybindRegistry {
    public static final KeyMapping PUSH_TO_TALK = new KeyMapping("key.verity.push_to_talk", (IKeyConflictContext)KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, 86, "category.verity.keys");
    public static final KeyMapping CYCLE_MIC = new KeyMapping("key.verity.cycle_mic", (IKeyConflictContext)KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, 77, "category.verity.keys");
    public static final KeyMapping TOGGLE_OLLAMA_PROGRESS = new KeyMapping("key.verity.toggle_ollama_progress", (IKeyConflictContext)KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, 79, "category.verity.keys");

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(PUSH_TO_TALK);
        event.register(CYCLE_MIC);
        event.register(TOGGLE_OLLAMA_PROGRESS);
    }
}

