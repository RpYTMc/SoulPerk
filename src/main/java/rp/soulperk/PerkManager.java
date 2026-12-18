package rp.soulperk;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * All world-facing perk logic: detection (Trigger A), break hand-off (Trigger B), per-tick
 * maintenance of the mod-owned modifiers, persistence hooks and command back-ends.
 *
 * <p>Every entry point is defensive: attribute instances may be null, attachments may be
 * missing, and nothing here throws into the server loop.
 */
public final class PerkManager {
	/** Vanilla's modifier id (same id on MOVEMENT_SPEED and MOVEMENT_EFFICIENCY). Never added by us. */
	public static final ResourceLocation VANILLA_ID = ResourceLocation.fromNamespaceAndPath("minecraft", "enchantment.soul_speed/feet");
	/** The mod's own modifier id, used on both attributes. */
	public static final ResourceLocation PERK_ID = ResourceLocation.fromNamespaceAndPath(SoulPerk.MOD_ID, "perk");
	/** Cheap insurance against a one-tick transient: the orphan must be seen on N consecutive ticks. */
	private static final int ORPHAN_TICKS_REQUIRED = 2;

	private final Map<UUID, Integer> orphanTicks = new HashMap<>();
	private volatile PerkConfig config;

	public PerkManager(PerkConfig config) {
		this.config = config;
	}

	public PerkConfig config() {
		return config;
	}

	public void setConfig(PerkConfig config) {
		this.config = config;
	}

	// ------------------------------------------------------------------ state

	/** Perk level of the player, 0 when none. */
	public int getLevel(ServerPlayer player) {
		Integer level = player.getAttached(PerkAttachments.PERK);
		return level == null ? 0 : PerkMath.clampLevel(level);
	}

	public boolean hasPerk(ServerPlayer player) {
		return getLevel(player) > 0;
	}

	public enum GrantResult {
		GRANTED, UPGRADED, DOWNGRADED, UNCHANGED
	}

	/**
	 * Shared grant path. With {@code force == false} a lower level never downgrades when
	 * {@code upgradeOnly} is set, and an equal level is a no-op (modifiers are still ensured).
	 */
	public GrantResult grant(ServerPlayer player, int level, boolean force, boolean notify) {
		level = PerkMath.clampLevel(level);
		int current = getLevel(player);
		boolean blockedDowngrade = !force && current > level && config.upgradeOnly;
		if (current == level || blockedDowngrade) {
			if (current > 0) {
				applyNow(player);
			}
			return GrantResult.UNCHANGED;
		}
		player.setAttached(PerkAttachments.PERK, level);
		applyNow(player);
		SoulPerk.LOGGER.debug("Granted Soul Speed perk {} to {} (previous {}, force={})", level, player.getName().getString(), current, force);
		if (notify) {
			PerkFeedback.gained(player, config, level);
		}
		if (current == 0) {
			return GrantResult.GRANTED;
		}
		return level > current ? GrantResult.UPGRADED : GrantResult.DOWNGRADED;
	}

	/** Removes attachment and modifiers. Returns whether the player had the perk. */
	public boolean removePerk(ServerPlayer player) {
		Integer previous = player.removeAttached(PerkAttachments.PERK);
		clearOwnModifiers(player);
		orphanTicks.remove(player.getUUID());
		if (previous != null) {
			SoulPerk.LOGGER.debug("Removed Soul Speed perk {} from {}", previous, player.getName().getString());
		}
		return previous != null;
	}

	public void setMessages(ServerPlayer player, boolean enabled) {
		player.setAttached(PerkAttachments.PREFS, PerkFeedback.prefs(player).withMessages(enabled));
	}

	// ------------------------------------------------------------------ tick

	public void onEndTick(MinecraftServer server) {
		PlayerList playerList = server.getPlayerList();
		if (playerList == null) {
			return;
		}
		for (ServerPlayer player : playerList.getPlayers()) {
			try {
				tickPlayer(player);
			} catch (RuntimeException e) {
				SoulPerk.LOGGER.warn("SoulPerk tick failed for {}", player.getName().getString(), e);
			}
		}
	}

	/**
	 * START_SERVER_TICK: runs after the C2S packet phase (where vanilla adds/removes its Soul Speed
	 * modifiers on landing via LivingEntity.checkFallDamage -> onChangedBlock) and before the world-phase
	 * tracker send, so the client never sees an intermediate stacked/missing state for one tick.
	 * Maintenance only; orphan detection stays in {@link #onEndTick}. applyNow() only dirties an
	 * attribute when the desired state differs, so this is a no-op on ordinary ticks.
	 */
	public void onStartTick(MinecraftServer server) {
		PlayerList playerList = server.getPlayerList();
		if (playerList == null) {
			return;
		}
		for (ServerPlayer player : playerList.getPlayers()) {
			try {
				if (!player.isRemoved() && player.connection != null && hasPerk(player)) {
					applyNow(player);
				}
			} catch (RuntimeException e) {
				SoulPerk.LOGGER.warn("SoulPerk start-tick failed for {}", player.getName().getString(), e);
			}
		}
	}

	private void tickPlayer(ServerPlayer player) {
		if (player.isRemoved() || player.connection == null) {
			return;
		}
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed == null) {
			return;
		}
		AttributeInstance efficiency = player.getAttribute(Attributes.MOVEMENT_EFFICIENCY);
		int feetLevel = SoulSpeedLevels.of(player.getItemBySlot(EquipmentSlot.FEET));
		AttributeModifier vanilla = speed.getModifier(VANILLA_ID);
		int level = getLevel(player);
		UUID uuid = player.getUUID();

		boolean orphan = vanilla != null && feetLevel == 0 && player.isAlive();
		// Trigger A is gated on detectGlitch. With detection off, a non-holder's orphan is none of our
		// business (vanilla's modifiers are left untouched, no tick counting); a perk HOLDER still gets
		// the orphan stripped so perk and orphan never stack, but is never granted/upgraded by it.
		if (orphan && (config.detectGlitch || level > 0)) {
			int seen = orphanTicks.merge(uuid, 1, Integer::sum);
			if (seen >= ORPHAN_TICKS_REQUIRED) {
				orphanTicks.remove(uuid);
				double orphanValue = vanilla.amount();
				stripVanilla(player, speed, efficiency);
				vanilla = null;
				if (config.detectGlitch) {
					int detected = PerkMath.levelFromValue(orphanValue);
					SoulPerk.LOGGER.debug("Detected orphaned Soul Speed modifier on {} (value {}, level {})",
							player.getName().getString(), orphanValue, detected);
					grant(player, detected, false, true);
					level = getLevel(player);
				} else {
					// maintain() below re-applies the full perk value now that vanilla == null.
					SoulPerk.LOGGER.debug("De-stacked orphaned Soul Speed modifier from perk holder {} (detectGlitch=false, no grant)",
							player.getName().getString());
				}
			}
		} else {
			if (!orphanTicks.isEmpty()) {
				orphanTicks.remove(uuid);
			}
			// Nicety: an efficiency-only orphan (speed one already gone) is just removed, same gating.
			if ((config.detectGlitch || level > 0) && vanilla == null && feetLevel == 0
					&& efficiency != null && efficiency.hasModifier(VANILLA_ID)) {
				efficiency.removeModifier(VANILLA_ID);
			}
		}

		if (level > 0) {
			maintain(player, level, speed, efficiency, vanilla);
		}
	}

	/** Brings the mod-owned modifiers to the desired state, dirtying attributes only when something changes. */
	private void maintain(ServerPlayer player, int level, AttributeInstance speed,
			@Nullable AttributeInstance efficiency, @Nullable AttributeModifier vanilla) {
		// The pause math keys off the PRESENCE of vanilla's /feet modifier, not off the worn boots: the
		// modifier is also present for a tick after an unequip or packet-phase break (vanilla only cleans
		// up in the player tick) and during Trigger A's orphan confirmation. With stackWithVanilla=false
		// the total is therefore max(perk, vanilla) in every window; feetLevel is only used for orphan
		// detection (tickPlayer) and status reporting.
		boolean vanillaPresent = vanilla != null;
		PerkMath.Desired desired = PerkMath.desired(
				config.speedForLevel(level),
				vanillaPresent,
				vanillaPresent ? vanilla.amount() : 0.0,
				config.stackWithVanilla,
				config.movementEfficiency);
		boolean changed = ensure(speed, desired.speedPresent(), desired.speedValue());
		if (efficiency != null) {
			changed |= ensure(efficiency, desired.efficiencyPresent(), 1.0);
		}
		if (changed) {
			SoulPerk.LOGGER.debug("Applied perk modifiers for {}: speed={} ({}), efficiency={}, vanillaPresent={}",
					player.getName().getString(), desired.speedPresent(), desired.speedValue(), desired.efficiencyPresent(), vanillaPresent);
		}
	}

	/** Returns true when the instance was modified (and therefore dirtied). */
	private static boolean ensure(AttributeInstance instance, boolean present, double value) {
		AttributeModifier existing = instance.getModifier(PERK_ID);
		if (!present) {
			if (existing != null) {
				instance.removeModifier(PERK_ID);
				return true;
			}
			return false;
		}
		if (existing != null
				&& existing.operation() == AttributeModifier.Operation.ADD_VALUE
				&& PerkMath.sameValue(existing.amount(), value)) {
			return false;
		}
		if (existing != null) {
			instance.removeModifier(PERK_ID);
		}
		instance.addTransientModifier(new AttributeModifier(PERK_ID, value, AttributeModifier.Operation.ADD_VALUE));
		return true;
	}

	private void clearOwnModifiers(ServerPlayer player) {
		removeOwn(player.getAttribute(Attributes.MOVEMENT_SPEED));
		removeOwn(player.getAttribute(Attributes.MOVEMENT_EFFICIENCY));
	}

	private static void removeOwn(@Nullable AttributeInstance instance) {
		if (instance != null && instance.hasModifier(PERK_ID)) {
			instance.removeModifier(PERK_ID);
		}
	}

	/** Orphan cleanup / holder de-stacking: the only place that touches vanilla's ids. Also clears vanilla's stale active flag. */
	private void stripVanilla(ServerPlayer player, AttributeInstance speed, @Nullable AttributeInstance efficiency) {
		speed.removeModifier(VANILLA_ID);
		if (efficiency != null) {
			efficiency.removeModifier(VANILLA_ID);
		}
		try {
			Enchantment soulSpeed = soulSpeedEnchantment(player.serverLevel());
			if (soulSpeed != null) {
				player.activeLocationDependentEnchantments().remove(soulSpeed);
			}
		} catch (RuntimeException e) {
			SoulPerk.LOGGER.debug("Could not clear vanilla's location-effect flag for {}", player.getName().getString(), e);
		}
	}

	private static @Nullable Enchantment soulSpeedEnchantment(ServerLevel level) {
		return level.registryAccess()
				.lookup(Registries.ENCHANTMENT)
				.flatMap(registry -> registry.get(Enchantments.SOUL_SPEED))
				.map(Holder.Reference::value)
				.orElse(null);
	}

	// ------------------------------------------------------------------ entry points

	/** Applies (or clears) the mod-owned modifiers for the player's current perk state right now. */
	public void applyNow(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed == null) {
			return;
		}
		int level = getLevel(player);
		if (level <= 0) {
			clearOwnModifiers(player);
			return;
		}
		AttributeInstance efficiency = player.getAttribute(Attributes.MOVEMENT_EFFICIENCY);
		maintain(player, level, speed, efficiency, speed.getModifier(VANILLA_ID));
	}

	/** Remove+add of our modifiers so the instances are dirtied and re-sent to the client. */
	public void forceResync(ServerPlayer player) {
		resyncOwn(player.getAttribute(Attributes.MOVEMENT_SPEED));
		resyncOwn(player.getAttribute(Attributes.MOVEMENT_EFFICIENCY));
		applyNow(player);
	}

	private static void resyncOwn(@Nullable AttributeInstance instance) {
		if (instance == null) {
			return;
		}
		AttributeModifier existing = instance.getModifier(PERK_ID);
		if (existing != null) {
			instance.removeModifier(PERK_ID);
			instance.addTransientModifier(existing);
		}
	}

	/** Trigger B: Soul Speed boots of the given level just broke in the FEET slot of this player. */
	public void onBootsBroke(ServerPlayer player, int level) {
		if (!config.grantOnBreak || !player.isAlive() || player.isRemoved()) {
			return;
		}
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed == null) {
			return;
		}
		boolean vanillaPresent = speed.hasModifier(VANILLA_ID);
		boolean onSoulBlock = isOnSoulBlock(player);
		SoulPerk.LOGGER.debug("Soul Speed {} boots broke on {} (vanillaPresent={}, onSoulBlock={})",
				level, player.getName().getString(), vanillaPresent, onSoulBlock);
		if (!vanillaPresent && !onSoulBlock) {
			return;
		}
		grant(player, level, false, true);
	}

	public static boolean isOnSoulBlock(ServerPlayer player) {
		try {
			return player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement()).is(BlockTags.SOUL_SPEED_BLOCKS);
		} catch (RuntimeException e) {
			return false;
		}
	}

	public void onJoin(ServerPlayer player) {
		if (hasPerk(player)) {
			applyNow(player);
			SoulPerk.LOGGER.debug("Re-applied Soul Speed perk {} for {} on join", getLevel(player), player.getName().getString());
		}
	}

	public void onLeave(ServerPlayer player) {
		orphanTicks.remove(player.getUUID());
	}

	public void onChangeWorld(ServerPlayer player) {
		if (hasPerk(player)) {
			forceResync(player);
		}
	}

	public void onRespawn(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean alive) {
		orphanTicks.remove(newPlayer.getUUID());
		// Preferences survive both cases (attachment is copyOnDeath, but ordering vs Fabric's transfer is not guaranteed).
		PerkPrefs prefs = oldPlayer.getAttached(PerkAttachments.PREFS);
		if (prefs != null && !newPlayer.hasAttached(PerkAttachments.PREFS)) {
			newPlayer.setAttached(PerkAttachments.PREFS, prefs);
		}
		Integer oldLevel = oldPlayer.getAttached(PerkAttachments.PERK);
		if (alive) {
			// End exit: same player, new entity. Fresh entity has no temporary modifiers.
			if (oldLevel != null && !newPlayer.hasAttached(PerkAttachments.PERK)) {
				newPlayer.setAttached(PerkAttachments.PERK, oldLevel);
			}
			applyNow(newPlayer);
			return;
		}
		// Death: the only automatic loss.
		newPlayer.removeAttached(PerkAttachments.PERK);
		clearOwnModifiers(newPlayer);
		if (oldLevel != null) {
			SoulPerk.LOGGER.debug("{} lost Soul Speed perk {} on death", newPlayer.getName().getString(), oldLevel);
			PerkFeedback.lost(newPlayer, config);
		}
	}

	// ------------------------------------------------------------------ status

	public record Status(int level, boolean speedApplied, double speedValue, boolean efficiencyApplied,
			boolean pausedByVanilla, boolean stackingWithVanilla, boolean vanillaOrphan) {
	}

	public Status status(ServerPlayer player) {
		int level = getLevel(player);
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		AttributeInstance efficiency = player.getAttribute(Attributes.MOVEMENT_EFFICIENCY);
		AttributeModifier ours = speed != null ? speed.getModifier(PERK_ID) : null;
		boolean efficiencyApplied = efficiency != null && efficiency.hasModifier(PERK_ID);
		boolean vanillaPresent = speed != null && speed.hasModifier(VANILLA_ID);
		int feetLevel = SoulSpeedLevels.of(player.getItemBySlot(EquipmentSlot.FEET));
		boolean vanillaActive = vanillaPresent && feetLevel > 0;
		return new Status(level, ours != null, ours != null ? ours.amount() : 0.0, efficiencyApplied,
				vanillaActive && !config.stackWithVanilla, vanillaActive && config.stackWithVanilla,
				vanillaPresent && feetLevel == 0);
	}
}
