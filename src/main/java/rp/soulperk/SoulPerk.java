package rp.soulperk;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * SoulPerk: turns the orphaned Soul Speed glitch into a persistent perk.
 * Server-side only in effect; the mod is a no-op on a client except for the integrated server.
 */
public class SoulPerk implements ModInitializer {
	public static final String MOD_ID = "soulperk";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static @Nullable PerkManager manager;

	/** Null until onInitialize has run (mixins guard against it). */
	public static @Nullable PerkManager manager() {
		return manager;
	}

	@Override
	public void onInitialize() {
		PerkConfig config = PerkConfig.load();
		PerkAttachments.init();
		PerkManager perkManager = new PerkManager(config);
		manager = perkManager;

		// START: reconcile after inbound packets (landing on/off soul sand) and before the tracker send.
		// END: detection + maintenance after the player tick (block-position changes).
		ServerTickEvents.START_SERVER_TICK.register(perkManager::onStartTick);
		ServerTickEvents.END_SERVER_TICK.register(perkManager::onEndTick);
		ServerPlayerEvents.JOIN.register(perkManager::onJoin);
		ServerPlayerEvents.LEAVE.register(perkManager::onLeave);
		ServerPlayerEvents.AFTER_RESPAWN.register(perkManager::onRespawn);
		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register(
				(player, origin, destination) -> perkManager.onChangeWorld(player));
		CommandRegistrationCallback.EVENT.register(
				(dispatcher, registryAccess, environment) -> SoulPerkCommand.register(dispatcher, perkManager));

		LOGGER.info("SoulPerk initialised (detectGlitch={}, grantOnBreak={}, movementEfficiency={}, stackWithVanilla={}, upgradeOnly={}, speedPerLevel={})",
				config.detectGlitch, config.grantOnBreak, config.movementEfficiency, config.stackWithVanilla, config.upgradeOnly,
				Arrays.toString(config.speedPerLevel));
	}
}
