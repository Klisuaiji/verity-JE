package varmite.verity.event;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import varmite.verity.Verity;
import varmite.verity.environment.items.ModItems;

/**
 * Implements the "open the box, get a Verity" ritual.
 *
 * <p>The Verity item is meant to be left inside a chest: as soon as the player closes a
 * (single or double) chest that still holds the box, the box is consumed and a Verity is
 * queued to spawn at that chest's position.
 *
 * <p>Ender chests and container entities (chest boats, chest minecarts) are skipped, because
 * the former is per player and the latter has no stable block position to spawn on.
 */
@EventBusSubscriber(modid = Verity.MOD_ID)
public final class ChestCloseHandler {

    private ChestCloseHandler() {
    }

    @SubscribeEvent
    public static void onChestClose(PlayerContainerEvent.Close event) {
        Player player = event.getEntity();
        // Container events fire on both sides; the inventory is only authoritative on the server.
        if (player.level().isClientSide()) {
            return;
        }
        if (!(event.getContainer() instanceof ChestMenu chestMenu)) {
            return;
        }
        // Only regular chests: barrels, hoppers, shulkers etc. are deliberately ignored.
        if (chestMenu.getType() != MenuType.GENERIC_9x3 && chestMenu.getType() != MenuType.GENERIC_9x6) {
            return;
        }
        if (chestMenu.getContainer() instanceof PlayerEnderChestContainer) {
            return;
        }
        if (chestMenu.getContainer() instanceof ContainerEntity) {
            return;
        }

        BlockPos chestPos = null;
        for (Slot slot : chestMenu.slots) {
            // Skip the player inventory slots that are part of the menu.
            if (slot.container == player.getInventory()) {
                continue;
            }
            if (!slot.getItem().is(ModItems.VERITY_ITEM.get())) {
                continue;
            }
            // Consume the box; the removed stack itself is not used further.
            slot.set(ItemStack.EMPTY);
            if (chestPos == null && slot.container instanceof BlockEntity blockEntity) {
                chestPos = blockEntity.getBlockPos();
            }
        }
        if (chestPos != null) {
            VeritySpawnScheduler.scheduleSpawn(player.level(), chestPos, 0);
        }
    }
}
