package varmite.verity.environment.items;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import varmite.verity.Verity;
import varmite.verity.entity.verity.VerityEntity;

/**
 * Resolves the appearance stored on a Verity item stack.
 *
 * <p>The authoritative variant list lives in {@link VerityEntity#VALID_VARIANTS};
 * this class must not keep a second copy (the two lists had already drifted apart).
 */
public final class VerityVariants {
    private VerityVariants() {
    }

    /** @return the stored, sanitised variant name of {@code stack}. */
    public static String fromStack(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return sanitize(tag.getString("VerityVariant"));
    }

    /** @return the texture of {@code variant}, falling back to the default appearance. */
    public static ResourceLocation entityTexture(String variant) {
        String safeVariant = sanitize(variant);
        if (!VerityEntity.VALID_VARIANTS.contains(safeVariant)) {
            safeVariant = VerityEntity.VARIANT_DEFAULT;
        }
        return ResourceLocation.fromNamespaceAndPath(Verity.MOD_ID,
                "textures/entity/" + safeVariant + ".png");
    }

    private static String sanitize(String variant) {
        if (variant == null || variant.isBlank()) {
            return VerityEntity.VARIANT_DEFAULT;
        }
        String cleaned = variant.endsWith(".png")
                ? variant.substring(0, variant.length() - 4)
                : variant;
        return VerityEntity.VALID_VARIANTS.contains(cleaned) ? cleaned : VerityEntity.VARIANT_DEFAULT;
    }
}
