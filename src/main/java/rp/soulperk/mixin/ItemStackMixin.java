package rp.soulperk.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rp.soulperk.BreakStash;
import rp.soulperk.SoulSpeedLevels;

import java.util.function.Consumer;

/**
 * Trigger B, part 1. {@code ItemStack.hurtAndBreak(int, ServerLevel, ServerPlayer, Consumer)} is the
 * single method that performs every break (setDamageValue -> shrink(1) -> breakCallback). Right
 * before shrink(1) the break is certain and the stack is still intact, so the exact Soul Speed
 * level can be read; at RETURN the stash is cleared so it can never leak into an unrelated break.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
	private static final String HURT_AND_BREAK =
			"hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Consumer;)V";

	@Inject(method = HURT_AND_BREAK, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
	private void soulperk$stashBreakingLevel(int damage, ServerLevel level, ServerPlayer player, Consumer<Item> breakCallback, CallbackInfo ci) {
		BreakStash.clear();
		ItemStack self = (ItemStack) (Object) this;
		int soulSpeed = SoulSpeedLevels.of(self);
		if (soulSpeed > 0) {
			BreakStash.set(self, soulSpeed);
		}
	}

	@Inject(method = HURT_AND_BREAK, at = @At("RETURN"))
	private void soulperk$clearStash(int damage, ServerLevel level, ServerPlayer player, Consumer<Item> breakCallback, CallbackInfo ci) {
		BreakStash.clear();
	}
}
