package rp.soulperk;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import org.jspecify.annotations.Nullable;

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
	public static final Identifier VANILLA_ID = Identifier.of("minecraft", "enchantment.soul_speed/feet");
	/** The mod's own modifier id, used on both attributes. */
	public static final Identifier PERK_ID = Identifier.of(SoulPerk.MOD_ID, "perk");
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
	public int getLevel(ServerPlayerEntity player) {
		Integer level = player.getAttached(PerkAttachments.PERK);
		return level == null ? 0 : PerkMath.clampLevel(level);
	}

	public boolean hasPerk(ServerPlayerEntity player) {
		return getLevel(player) > 0;
	}

	public enum GrantResult {
		GRANTED, UPGRADED, DOWNGRADED, UNCHANGED
	}

	/**
	 * Shared grant path. With {@code force == false} a lower level never downgrades when
	 * {@code upgradeOnly} is set, and an equal level is a no-op (modifiers are still ensured).
	 */
	public GrantResult grant(ServerPlayerEntity player, int level, boolean force, boolean notify) {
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
	public boolean removePerk(ServerPlayerEntity player) {
		Integer previous = player.removeAttached(PerkAttachments.PERK);
		clearOwnModifiers(player);
		orphanTicks.remove(player.getUuid());
		if (previous != null) {
			SoulPerk.LOGGER.debug("Removed Soul Speed perk {} from {}", previous, player.getName().getString());
		}
		return previous != null;
	}

	public void setMessages(ServerPlayerEntity player, boolean enabled) {
		player.setAttached(PerkAttachments.PREFS, PerkFeedback.prefs(player).withMessages(enabled));
	}

	// ------------------------------------------------------------------ tick

	public void onEndTick(MinecraftServer server) {
		PlayerManager playerManager = server.getPlayerManager();
		if (playerManager == null) {
			return;
		}
		for (ServerPlayerEntity player : playerManager.getPlayerList()) {
			try {
				tickPlayer(player);
			} catch (RuntimeException e) {
				SoulPerk.LOGGER.warn("SoulPerk tick failed for {}", player.getName().getString(), e);
			}
		}
	}

	/**
	 * START_SERVER_TICK: runs after the C2S packet phase (where vanilla adds/removes its Soul Speed
	 * modifiers on landing via LivingEntity.fall -> applyMovementEffects) and before the world-phase
	 * tracker send, so the client never sees an intermediate stacked/missing state for one tick.
	 * Maintenance only; orphan detection stays in {@link #onEndTick}. applyNow() only dirties an
	 * attribute when the desired state differs, so this is a no-op on ordinary ticks.
	 */
	public void onStartTick(MinecraftServer server) {
		PlayerManager playerManager = server.getPlayerManager();
		if (playerManager == null) {
			return;
		}
		for (ServerPlayerEntity player : playerManager.getPlayerList()) {
			try {
				if (!player.isRemoved() && player.networkHandler != null && hasPerk(player)) {
					applyNow(player);
				}
			} catch (RuntimeException e) {
				SoulPerk.LOGGER.warn("SoulPerk start-tick failed for {}", player.getName().getString(), e);
			}
		}
	}

	private void tickPlayer(ServerPlayerEntity player) {
		if (player.isRemoved() || player.networkHandler == null) {
			return;
		}
		EntityAttributeInstance speed = player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
		if (speed == null) {
			return;
		}
		EntityAttributeInstance efficiency = player.getAttributeInstance(EntityAttributes.MOVEMENT_EFFICIENCY);
		int feetLevel = SoulSpeedLevels.of(player.getEquippedStack(EquipmentSlot.FEET));
		EntityAttributeModifier vanilla = speed.getModifier(VANILLA_ID);
		int level = getLevel(player);
		UUID uuid = player.getUuid();

		boolean orphan = vanilla != null && feetLevel == 0 && player.isAlive();
		// Trigger A is gated on detectGlitch. With detection off, a non-holder's orphan is none of our
		// business (vanilla's modifiers are left untouched, no tick counting); a perk HOLDER still gets
		// the orphan stripped so perk and orphan never stack, but is never granted/upgraded by it.
		if (orphan && (config.detectGlitch || level > 0)) {
			int seen = orphanTicks.merge(uuid, 1, Integer::sum);
			if (seen >= ORPHAN_TICKS_REQUIRED) {
				orphanTicks.remove(uuid);
				double orphanValue = vanilla.value();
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
	private void maintain(ServerPlayerEntity player, int level, EntityAttributeInstance speed,
			@Nullable EntityAttributeInstance efficiency, @Nullable EntityAttributeModifier vanilla) {
		// The pause math keys off the PRESENCE of vanilla's /feet modifier, not off the worn boots: the
		// modifier is also present for a tick after an unequip or packet-phase break (vanilla only cleans
		// up in the player tick) and during Trigger A's orphan confirmation. With stackWithVanilla=false
		// the total is therefore max(perk, vanilla) in every window; feetLevel is only used for orphan
		// detection (tickPlayer) and status reporting.
		boolean vanillaPresent = vanilla != null;
		PerkMath.Desired desired = PerkMath.desired(
				config.speedForLevel(level),
				vanillaPresent,
				vanillaPresent ? vanilla.value() : 0.0,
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
	private static boolean ensure(EntityAttributeInstance instance, boolean present, double value) {
		EntityAttributeModifier existing = instance.getModifier(PERK_ID);
		if (!present) {
			if (existing != null) {
				instance.removeModifier(PERK_ID);
				return true;
			}
			return false;
		}
		if (existing != null
				&& existing.operation() == EntityAttributeModifier.Operation.ADD_VALUE
				&& PerkMath.sameValue(existing.value(), value)) {
			return false;
		}
		if (existing != null) {
			instance.removeModifier(PERK_ID);
		}
		instance.addTemporaryModifier(new EntityAttributeModifier(PERK_ID, value, EntityAttributeModifier.Operation.ADD_VALUE));
		return true;
	}

	private void clearOwnModifiers(ServerPlayerEntity player) {
		removeOwn(player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED));
		removeOwn(player.getAttributeInstance(EntityAttributes.MOVEMENT_EFFICIENCY));
	}

	private static void removeOwn(@Nullable EntityAttributeInstance instance) {
		if (instance != null && instance.hasModifier(PERK_ID)) {
			instance.removeModifier(PERK_ID);
		}
	}

	/** Orphan cleanup / holder de-stacking: the only place that touches vanilla's ids. Also clears vanilla's stale active flag. */
	private void stripVanilla(ServerPlayerEntity player, EntityAttributeInstance speed, @Nullable EntityAttributeInstance efficiency) {
		speed.removeModifier(VANILLA_ID);
		if (efficiency != null) {
			efficiency.removeModifier(VANILLA_ID);
		}
		try {
			Enchantment soulSpeed = soulSpeedEnchantment(player.getEntityWorld());
			if (soulSpeed != null) {
				player.getLocationBasedEnchantmentEffects(EquipmentSlot.FEET).remove(soulSpeed);
			}
		} catch (RuntimeException e) {
			SoulPerk.LOGGER.debug("Could not clear vanilla's location-effect flag for {}", player.getName().getString(), e);
		}
	}

	private static @Nullable Enchantment soulSpeedEnchantment(ServerWorld world) {
		return world.getRegistryManager()
				.getOptional(RegistryKeys.ENCHANTMENT)
				.flatMap(registry -> registry.getOptional(Enchantments.SOUL_SPEED))
				.map(RegistryEntry.Reference::value)
				.orElse(null);
	}

	// ------------------------------------------------------------------ entry points

	/** Applies (or clears) the mod-owned modifiers for the player's current perk state right now. */
	public void applyNow(ServerPlayerEntity player) {
		EntityAttributeInstance speed = player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
		if (speed == null) {
			return;
		}
		int level = getLevel(player);
		if (level <= 0) {
			clearOwnModifiers(player);
			return;
		}
		EntityAttributeInstance efficiency = player.getAttributeInstance(EntityAttributes.MOVEMENT_EFFICIENCY);
		maintain(player, level, speed, efficiency, speed.getModifier(VANILLA_ID));
	}

	/** Remove+add of our modifiers so the instances are dirtied and re-sent to the client. */
	public void forceResync(ServerPlayerEntity player) {
		resyncOwn(player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED));
		resyncOwn(player.getAttributeInstance(EntityAttributes.MOVEMENT_EFFICIENCY));
		applyNow(player);
	}

	private static void resyncOwn(@Nullable EntityAttributeInstance instance) {
		if (instance == null) {
			return;
		}
		EntityAttributeModifier existing = instance.getModifier(PERK_ID);
		if (existing != null) {
			instance.removeModifier(PERK_ID);
			instance.addTemporaryModifier(existing);
		}
	}

	/** Trigger B: Soul Speed boots of the given level just broke in the FEET slot of this player. */
	public void onBootsBroke(ServerPlayerEntity player, int level) {
		if (!config.grantOnBreak || !player.isAlive() || player.isRemoved()) {
			return;
		}
		EntityAttributeInstance speed = player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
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

	public static boolean isOnSoulBlock(ServerPlayerEntity player) {
		try {
			return player.getEntityWorld().getBlockState(player.getVelocityAffectingPos()).isIn(BlockTags.SOUL_SPEED_BLOCKS);
		} catch (RuntimeException e) {
			return false;
		}
	}

	public void onJoin(ServerPlayerEntity player) {
		if (hasPerk(player)) {
			applyNow(player);
			SoulPerk.LOGGER.debug("Re-applied Soul Speed perk {} for {} on join", getLevel(player), player.getName().getString());
		}
	}

	public void onLeave(ServerPlayerEntity player) {
		orphanTicks.remove(player.getUuid());
	}

	public void onChangeWorld(ServerPlayerEntity player) {
		if (hasPerk(player)) {
			forceResync(player);
		}
	}

	public void onRespawn(ServerPlayerEntity oldPlayer, ServerPlayerEntity newPlayer, boolean alive) {
		orphanTicks.remove(newPlayer.getUuid());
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

	public Status status(ServerPlayerEntity player) {
		int level = getLevel(player);
		EntityAttributeInstance speed = player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
		EntityAttributeInstance efficiency = player.getAttributeInstance(EntityAttributes.MOVEMENT_EFFICIENCY);
		EntityAttributeModifier ours = speed != null ? speed.getModifier(PERK_ID) : null;
		boolean efficiencyApplied = efficiency != null && efficiency.hasModifier(PERK_ID);
		boolean vanillaPresent = speed != null && speed.hasModifier(VANILLA_ID);
		int feetLevel = SoulSpeedLevels.of(player.getEquippedStack(EquipmentSlot.FEET));
		boolean vanillaActive = vanillaPresent && feetLevel > 0;
		return new Status(level, ours != null, ours != null ? ours.value() : 0.0, efficiencyApplied,
				vanillaActive && !config.stackWithVanilla, vanillaActive && config.stackWithVanilla,
				vanillaPresent && feetLevel == 0);
	}
}
