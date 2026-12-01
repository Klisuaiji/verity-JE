package varmite.verity.triggers;

import net.minecraft.resources.ResourceLocation;

/**
 * Advancement trigger {@code verity:favoritesong}.
 */
public class FavoriteSongTrigger extends VerityTrigger {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("verity", "favoritesong");

    public FavoriteSongTrigger() {
        super(ID);
    }
}
