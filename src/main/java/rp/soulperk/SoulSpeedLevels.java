package rp.soulperk;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;

/** Reads a stack's Soul Speed level without a registry lookup (matches by registry key). */
public final class SoulSpeedLevels {
	private SoulSpeedLevels() {
	}

	public static int of(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return 0;
		}
		ItemEnchantmentsComponent enchantments = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
		if (enchantments == null || enchantments.isEmpty()) {
			return 0;
		}
		for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : enchantments.getEnchantmentEntries()) {
			RegistryEntry<Enchantment> key = entry.getKey();
			if (key != null && key.matchesKey(Enchantments.SOUL_SPEED)) {
				return entry.getIntValue();
			}
		}
		return 0;
	}
}
