package rp.soulperk.mixin;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rp.soulperk.BreakStash;
import rp.soulperk.SoulSpeedLevels;

import java.util.function.Consumer;

/**
 * Trigger B, part 1. {@code ItemStack.onDurabilityChange(int, ServerPlayerEntity, Consumer)} is the
 * single private method that performs every break (setDamage -> decrement(1) -> breakCallback). At
 * HEAD the stack is still intact, so the exact Soul Speed level can be read; at RETURN the stash is
 * cleared so it can never leak into an unrelated break.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
	@Inject(method = "onDurabilityChange", at = @At("HEAD"))
	private void soulperk$stashBreakingLevel(int damage, ServerPlayerEntity player, Consumer<Item> breakCallback, CallbackInfo ci) {
		BreakStash.clear();
		ItemStack self = (ItemStack) (Object) this;
		if (!self.isDamageable() || damage < self.getMaxDamage()) {
			return; // will not break on this change
		}
		int level = SoulSpeedLevels.of(self);
		if (level > 0) {
			BreakStash.set(self, level);
		}
	}

	@Inject(method = "onDurabilityChange", at = @At("RETURN"))
	private void soulperk$clearStash(int damage, ServerPlayerEntity player, Consumer<Item> breakCallback, CallbackInfo ci) {
		BreakStash.clear();
	}
}
