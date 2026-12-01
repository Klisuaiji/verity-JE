package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:goodkarma}.
 */
public class GoodKarmaTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "goodkarma");

    public GoodKarmaTrigger() {
        super(ID);
    }
}
