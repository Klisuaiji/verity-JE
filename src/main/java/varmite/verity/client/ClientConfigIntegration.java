package varmite.verity.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import varmite.verity.VerityClient;

/**
 * Client-only config screen wiring.
 *
 * <p>This class must stay separate from {@link varmite.verity.Verity}: the mod constructor
 * runs on a dedicated server too, and {@code IConfigScreenFactory}'s method signature
 * mentions {@code Screen}, a client-only class. Referencing it from the constructor makes
 * the JVM link {@code Screen} while the mod is being constructed, which the NeoForge
 * distribution transformer rejects ("Attempted to load class ... for invalid dist
 * DEDICATED_SERVER") and the whole mod fails to load.
 */
public final class ClientConfigIntegration {
    private ClientConfigIntegration() {
    }

    /** Registers the YetAnotherConfigLib screen for this mod. Client side only. */
    public static void register(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (IConfigScreenFactory) (modContainer, parent) -> VerityClient.createYACLScreen(parent));
    }
}
