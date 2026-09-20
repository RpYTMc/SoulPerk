package rp.soulperk;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** Per-player preferences; survives death (attachment registered with copyOnDeath()). */
public record PerkPrefs(boolean messages) {
	public static final PerkPrefs DEFAULT = new PerkPrefs(true);

	public static final Codec<PerkPrefs> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.BOOL.optionalFieldOf("messages", true).forGetter(PerkPrefs::messages)
	).apply(instance, PerkPrefs::new));

	public PerkPrefs withMessages(boolean value) {
		return new PerkPrefs(value);
	}
}
