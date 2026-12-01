package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:karmachange}.
 */
public class KarmaChangeTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "karmachange");

    public KarmaChangeTrigger() {
        super(ID);
    }
}
