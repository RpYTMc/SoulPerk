package rp.soulperk;

import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Player-facing feedback. Uses Text.literal only (vanilla clients never get the mod's lang file)
 * and sends sounds as a direct packet so the player themself hears them.
 */
public final class PerkFeedback {
	private PerkFeedback() {
	}

	public static PerkPrefs prefs(ServerPlayerEntity player) {
		PerkPrefs prefs = player.getAttached(PerkAttachments.PREFS);
		return prefs != null ? prefs : PerkPrefs.DEFAULT;
	}

	public static boolean wantsMessages(ServerPlayerEntity player) {
		return prefs(player).messages();
	}

	public static void gained(ServerPlayerEntity player, PerkConfig cfg, int level) {
		if (!wantsMessages(player)) {
			return;
		}
		actionBar(player, cfg, Text.literal(cfg.gainedMessage(level)).formatted(Formatting.AQUA));
		sound(player, cfg, SoundEvents.PARTICLE_SOUL_ESCAPE, 1.0F, 1.2F);
	}

	public static void lost(ServerPlayerEntity player, PerkConfig cfg) {
		if (!wantsMessages(player)) {
			return;
		}
		actionBar(player, cfg, Text.literal(cfg.lostMessage()).formatted(Formatting.RED));
		sound(player, cfg, SoundEvents.ENTITY_ITEM_BREAK, 1.0F, 0.8F);
	}

	/** Chat feedback used by commands; not gated by prefs (the player asked for it). */
	public static void chat(ServerPlayerEntity player, String message, Formatting color) {
		if (player.networkHandler == null) {
			return;
		}
		player.sendMessage(Text.literal(message).formatted(color), false);
	}

	private static void actionBar(ServerPlayerEntity player, PerkConfig cfg, Text text) {
		if (cfg.feedback == null || !cfg.feedback.actionBar || player.networkHandler == null) {
			return;
		}
		player.sendMessage(text, true);
	}

	private static void sound(ServerPlayerEntity player, PerkConfig cfg, RegistryEntry<SoundEvent> sound, float volume, float pitch) {
		if (cfg.feedback == null || !cfg.feedback.sound || player.networkHandler == null || sound == null) {
			return;
		}
		player.networkHandler.sendPacket(new PlaySoundS2CPacket(
				sound, SoundCategory.PLAYERS,
				player.getX(), player.getY(), player.getZ(),
				volume, pitch, player.getRandom().nextLong()));
	}
}
