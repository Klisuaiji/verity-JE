package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:threedays}.
 */
public class ThreeDaysTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "threedays");

    public ThreeDaysTrigger() {
        super(ID);
    }
}
