package rp.soulperk;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Reads a stack's Soul Speed level without a registry lookup (matches by registry key). */
public final class SoulSpeedLevels {
	private SoulSpeedLevels() {
	}

	public static int of(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return 0;
		}
		ItemEnchantments enchantments = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
		if (enchantments == null || enchantments.isEmpty()) {
			return 0;
		}
		for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
			Holder<Enchantment> key = entry.getKey();
			if (key != null && key.is(Enchantments.SOUL_SPEED)) {
				return entry.getIntValue();
			}
		}
		return 0;
	}
}
