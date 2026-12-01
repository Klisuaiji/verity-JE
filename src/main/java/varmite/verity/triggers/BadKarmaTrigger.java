package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:badkarma}.
 */
public class BadKarmaTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "badkarma");

    public BadKarmaTrigger() {
        super(ID);
    }
}
