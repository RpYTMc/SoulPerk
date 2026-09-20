package rp.soulperk.mixin;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rp.soulperk.BreakStash;
import rp.soulperk.PerkManager;
import rp.soulperk.SoulPerk;

/**
 * Trigger B, part 2. {@code LivingEntity.sendEquipmentBreakStatus(Item, EquipmentSlot)} is the
 * break callback vanilla passes for equipment (it runs synchronously inside onDurabilityChange,
 * after the stack was emptied). Consumes the stash and hands the exact level to the manager.
 * No-op unless the owner is a ServerPlayerEntity and the slot is FEET.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
	@Inject(method = "sendEquipmentBreakStatus", at = @At("HEAD"))
	private void soulperk$onEquipmentBreak(Item item, EquipmentSlot slot, CallbackInfo ci) {
		BreakStash.Entry entry = BreakStash.consume();
		if (entry == null || slot != EquipmentSlot.FEET) {
			return;
		}
		if (!((Object) this instanceof ServerPlayerEntity player)) {
			return;
		}
		PerkManager manager = SoulPerk.manager();
		if (manager == null) {
			return;
		}
		ItemStack equipped = player.getEquippedStack(EquipmentSlot.FEET);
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
