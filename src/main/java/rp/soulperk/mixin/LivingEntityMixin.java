package rp.soulperk.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rp.soulperk.BreakStash;
import rp.soulperk.PerkManager;
import rp.soulperk.SoulPerk;

/**
 * Trigger B, part 2. {@code LivingEntity.onEquippedItemBroken(ItemStack, EquipmentSlot)} is the
 * break callback vanilla passes for equipment (it runs synchronously inside applyDamage,
 * after the stack was emptied; the argument is a copy of the stack taken before that). At HEAD
 * vanilla has not yet removed the broken stack's location-based modifiers. Consumes the stash and
 * hands the exact level to the manager.
 * No-op unless the owner is a ServerPlayer and the slot is FEET.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
	@Inject(method = "onEquippedItemBroken", at = @At("HEAD"))
	private void soulperk$onEquipmentBreak(ItemStack broken, EquipmentSlot slot, CallbackInfo ci) {
		BreakStash.Entry entry = BreakStash.consume();
		if (entry == null || slot != EquipmentSlot.FEET) {
			return;
		}
		if (!((Object) this instanceof ServerPlayer player)) {
			return;
		}
		PerkManager manager = SoulPerk.manager();
		if (manager == null) {
			return;
		}
		ItemStack equipped = player.getItemBySlot(EquipmentSlot.FEET);
		if (equipped != entry.stack() && !equipped.isEmpty()) {
			return; // some other stack broke, not the boots in the FEET slot
		}
		try {
			manager.onBootsBroke(player, entry.level());
		} catch (RuntimeException e) {
			SoulPerk.LOGGER.warn("SoulPerk break handler failed for {}", player.getName().getString(), e);
		}
	}
}
