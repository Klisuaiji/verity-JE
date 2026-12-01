package varmite.verity.environment.items;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import varmite.verity.Verity;
import varmite.verity.environment.items.VerityItem;

public class ModItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, Verity.MOD_ID);

    // 1.21 removed RecordItem: the disc metadata now lives in the jukebox_song data
    // registry (data/verity/jukebox_song/*.json) and the item only carries the
    // JUKEBOX_PLAYABLE component.
    public static final ResourceKey<JukeboxSong> VERITY_DISC_SONG = ResourceKey.create(Registries.JUKEBOX_SONG, ResourceLocation.fromNamespaceAndPath(Verity.MOD_ID, "verity_disc"));
    public static final ResourceKey<JukeboxSong> VERITY_EDIT_DISC_SONG = ResourceKey.create(Registries.JUKEBOX_SONG, ResourceLocation.fromNamespaceAndPath(Verity.MOD_ID, "verity_edit_disc"));

    public static final DeferredHolder<Item, Item> VERITY_ITEM = ITEMS.register("verity_item", () -> new VerityItem(new Item.Properties()));
    public static final DeferredHolder<Item, Item> FLASHLIGHT = ITEMS.register("flashlight", () -> new Item(new Item.Properties()));
    public static final DeferredHolder<Item, Item> VERITY_DISC = ITEMS.register("verity_disc", () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE).jukeboxPlayable(VERITY_DISC_SONG)));
    public static final DeferredHolder<Item, Item> VERITY_EDIT_DISC = ITEMS.register("verity_edit_disc", () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE).jukeboxPlayable(VERITY_EDIT_DISC_SONG)));

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }
}
