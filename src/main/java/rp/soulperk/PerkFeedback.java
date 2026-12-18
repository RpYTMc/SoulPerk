package rp.soulperk;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Player-facing feedback. Uses Component.literal only (vanilla clients never get the mod's lang file)
 * and sends sounds as a direct packet so the player themself hears them.
 */
public final class PerkFeedback {
	private PerkFeedback() {
	}

	public static PerkPrefs prefs(ServerPlayer player) {
		PerkPrefs prefs = player.getAttached(PerkAttachments.PREFS);
		return prefs != null ? prefs : PerkPrefs.DEFAULT;
	}

	public static boolean wantsMessages(ServerPlayer player) {
		return prefs(player).messages();
	}

	public static void gained(ServerPlayer player, PerkConfig cfg, int level) {
		if (!wantsMessages(player)) {
			return;
		}
		actionBar(player, cfg, Component.literal(cfg.gainedMessage(level)).withStyle(ChatFormatting.AQUA));
		sound(player, cfg, SoundEvents.SOUL_ESCAPE, 1.0F, 1.2F);
	}

	public static void lost(ServerPlayer player, PerkConfig cfg) {
		if (!wantsMessages(player)) {
			return;
		}
		actionBar(player, cfg, Component.literal(cfg.lostMessage()).withStyle(ChatFormatting.RED));
		sound(player, cfg, BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.ITEM_BREAK), 1.0F, 0.8F);
	}

	/** Chat feedback used by commands; not gated by prefs (the player asked for it). */
	public static void chat(ServerPlayer player, String message, ChatFormatting color) {
		if (player.connection == null) {
			return;
		}
		player.displayClientMessage(Component.literal(message).withStyle(color), false);
	}

	private static void actionBar(ServerPlayer player, PerkConfig cfg, Component text) {
		if (cfg.feedback == null || !cfg.feedback.actionBar || player.connection == null) {
			return;
		}
		player.displayClientMessage(text, true);
	}

	private static void sound(ServerPlayer player, PerkConfig cfg, Holder<SoundEvent> sound, float volume, float pitch) {
		if (cfg.feedback == null || !cfg.feedback.sound || player.connection == null || sound == null) {
			return;
		}
		player.connection.send(new ClientboundSoundPacket(
				sound, SoundSource.PLAYERS,
				player.getX(), player.getY(), player.getZ(),
				volume, pitch, player.getRandom().nextLong()));
	}
}
