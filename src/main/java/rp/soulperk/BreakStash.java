package rp.soulperk;

import net.minecraft.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Hand-off between the two Trigger-B mixins. {@code ItemStackMixin} records the Soul Speed
 * level of a stack that is about to break (HEAD of onDurabilityChange, while the stack is still
 * intact) and clears it again at RETURN; {@code LivingEntityMixin} consumes it inside the break
 * callback ({@code sendEquipmentBreakStatus}), which runs synchronously in between.
 */
public final class BreakStash {
	public record Entry(ItemStack stack, int level) {
	}

	private static final ThreadLocal<@Nullable Entry> CURRENT = new ThreadLocal<>();

	private BreakStash() {
	}

	public static void set(ItemStack stack, int level) {
		CURRENT.set(new Entry(stack, level));
	}

	public static @Nullable Entry consume() {
		Entry e = CURRENT.get();
		if (e != null) {
			CURRENT.remove();
		}
		return e;
	}

	public static void clear() {
		CURRENT.remove();
	}
}
