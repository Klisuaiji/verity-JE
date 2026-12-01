package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:open_box}.
 */
public class OpenBoxTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "open_box");

    public OpenBoxTrigger() {
        super(ID);
    }
}
