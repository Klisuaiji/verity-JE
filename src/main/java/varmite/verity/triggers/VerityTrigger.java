package varmite.verity.triggers;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.CriterionValidator;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Shared base for the mod's ten "milestone" advancement triggers.
 *
 * <p>None of them carries conditions: the JSON only has a bare {@code "trigger": "verity:x"}.
 * That makes the ten trigger classes structurally identical, so the serialization plumbing
 * lives here once and each subclass only supplies its id.
 */
public abstract class VerityTrigger extends SimpleCriterionTrigger<VerityTrigger.Instance> {
    private final ResourceLocation id;

    protected VerityTrigger(ResourceLocation id) {
        this.id = id;
    }

    public ResourceLocation getId() {
        return this.id;
    }

    @Override
    public Codec<Instance> codec() {
        return Instance.CODEC;
    }

    /** Awards the advancement to {@code player}. Must be called on the server thread. */
    public void trigger(ServerPlayer player) {
        this.trigger(player, instance -> true);
    }

    /** Condition-less criterion instance (unit codec). */
    public static final class Instance implements SimpleCriterionTrigger.SimpleInstance {
        public static final Codec<Instance> CODEC = MapCodec.unit(new Instance()).codec();

        private final ContextAwarePredicate player = ContextAwarePredicate.create();

        private Instance() {
        }

        @Override
        public Optional<ContextAwarePredicate> player() {
            return Optional.of(this.player);
        }

        @Override
        public void validate(CriterionValidator validator) {
            // No player predicate to validate.
        }
    }
}
