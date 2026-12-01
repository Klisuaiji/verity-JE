package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:playsound}.
 */
public class PlaySoundTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "playsound");

    public PlaySoundTrigger() {
        super(ID);
    }
}
