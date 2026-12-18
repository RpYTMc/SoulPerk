package rp.soulperk.test;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import rp.soulperk.PerkAttachments;
import rp.soulperk.PerkFeedback;
import rp.soulperk.PerkManager;
import rp.soulperk.PermissionGate;
import rp.soulperk.SoulPerk;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Server game tests ({@code ./gradlew runGameTest}). Every test drives the real mod on a real
 * {@link ServerPlayer} that joined through the player list on an embedded connection, so the
 * mixins, the attachments, the tick handlers and the respawn events all run as they do in play.
 * The expected numbers are vanilla's Soul Speed values, which are also the default config.
 */
public class SoulPerkGameTest {
	/** Block the test player stands on, relative to the test structure. */
	private static final BlockPos FLOOR = new BlockPos(3, 1, 3);
	/** Vanilla Soul Speed movement_speed bonus for levels I, II, III. */
	private static final double[] SPEED = {0.0405, 0.0510, 0.0615};
	private static final double EPSILON = 1.0E-9;
	/** Vanilla computes its own bonus in floats (0.0615F is 0.06149999797...). */
	private static final double VANILLA_EPSILON = 1.0E-6;
	/** Ticks to let the mod's start/end tick handlers settle (orphan detection needs two). */
	private static final int SETTLE_TICKS = 5;

	// ------------------------------------------------------------------ (a) the mod is in

	@GameTest
	public void mixinsAreApplied(GameTestHelper helper) {
		manager(helper);
		check(helper, hasMergedHandler(ItemStack.class, "soulperk$stashBreakingLevel"),
				"ItemStackMixin HEAD handler is not in ItemStack");
		check(helper, hasMergedHandler(ItemStack.class, "soulperk$clearStash"),
				"ItemStackMixin RETURN handler is not in ItemStack");
		check(helper, hasMergedHandler(LivingEntity.class, "soulperk$onEquipmentBreak"),
				"LivingEntityMixin handler is not in LivingEntity");
		helper.succeed();
	}

	// ------------------------------------------------------------------ (b) granting

	@GameTest
	public void grantAppliesLevelCorrectModifiers(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		for (int level = 1; level <= 3; level++) {
			ServerPlayer player = join(helper, "sp_grant" + level, standOn(helper, Blocks.STONE));
			expectNoPerk(helper, manager, player);
			manager.grant(player, level, true, false);
			expectPerk(helper, manager, player, level);
			leave(player);
		}
		helper.succeed();
	}

	@GameTest
	public void commandsAndPermissions(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = join(helper, "sp_command", standOn(helper, Blocks.STONE));

		check(helper, PermissionGate.use().test(player.createCommandSourceStack()), "soulperk.use should default to everyone");
		check(helper, !PermissionGate.admin().test(player.createCommandSourceStack()), "soulperk.admin must not be granted to a non-operator");
		check(helper, PermissionGate.admin().test(server.createCommandSourceStack()), "soulperk.admin should be granted to the console");
		check(helper, PermissionGate.useOrAdmin().test(player.createCommandSourceStack()), "/soulperk should be visible to everyone by default");
		// The command tree a client is sent is filtered with the player's parse context.
		check(helper, allows(PermissionGate.use(), ParseContext.of(player)), "soulperk.use should default to everyone in the command tree");
		check(helper, !allows(PermissionGate.admin(), ParseContext.of(player)), "soulperk.admin is in a non-operator's command tree");
		// An entity that is not a player, and a context that has nothing but a permission level.
		Entity stand = helper.spawn(EntityTypes.ARMOR_STAND, FLOOR.above());
		check(helper, allows(PermissionGate.use(), stand), "soulperk.use should default to yes for an entity");
		check(helper, !allows(PermissionGate.admin(), stand), "soulperk.admin must not be granted to an entity without op level");
		check(helper, allows(PermissionGate.admin(), levelOnly(PermissionLevel.GAMEMASTERS)), "soulperk.admin should be granted at op level 2");
		check(helper, !allows(PermissionGate.admin(), levelOnly(PermissionLevel.ALL)), "soulperk.admin must not be granted below op level 2");
		check(helper, allows(PermissionGate.useOrAdmin(), levelOnly(PermissionLevel.ALL)), "/soulperk should default to everyone at any level");
		stand.discard();

		run(server, player.createCommandSourceStack(), "soulperk admin give sp_command 2");
		expectNoPerk(helper, manager, player);

		run(server, server.createCommandSourceStack(), "soulperk admin give sp_command 2");
		expectPerk(helper, manager, player, 2);

		run(server, player.createCommandSourceStack(), "soulperk messages off");
		check(helper, !PerkFeedback.wantsMessages(player), "/soulperk messages off did not turn the messages off");

		run(server, player.createCommandSourceStack(), "soulperk remove");
		expectNoPerk(helper, manager, player);

		leave(player);
		helper.succeed();
	}

	/** What LuckPerms does: a permission provider answers for a node and overrides the default. */
	@GameTest
	public void permissionProviderOverridesTheDefaults(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer admin = join(helper, "sp_perm_admin", standOn(helper, Blocks.STONE));
		ServerPlayer denied = join(helper, "sp_perm_denied", standOn(helper, Blocks.STONE));
		PermissionCheckEvent.EVENT.register((source, permission) -> {
			String name = source.getTextName();
			if ("sp_perm_admin".equals(name) && PermissionGate.ADMIN.equals(permission)) {
				return TriState.TRUE;
			}
			if ("sp_perm_denied".equals(name) && PermissionGate.USE.equals(permission)) {
				return TriState.FALSE;
			}
			return TriState.DEFAULT;
		});

		check(helper, PermissionGate.admin().test(admin.createCommandSourceStack()), "the provider's yes for soulperk.admin was not used");
		check(helper, allows(PermissionGate.admin(), ParseContext.of(admin)), "the provider's yes for soulperk.admin was not used for the command tree");
		run(server, admin.createCommandSourceStack(), "soulperk admin give sp_perm_denied 3");
		expectPerk(helper, manager, denied, 3);

		check(helper, !PermissionGate.use().test(denied.createCommandSourceStack()), "the provider's no for soulperk.use was not used");
		check(helper, !PermissionGate.useOrAdmin().test(denied.createCommandSourceStack()), "a player without soulperk.use and soulperk.admin can see /soulperk");
		check(helper, !allows(PermissionGate.useOrAdmin(), ParseContext.of(denied)), "/soulperk is in the command tree of a player without soulperk.use and soulperk.admin");
		run(server, denied.createCommandSourceStack(), "soulperk remove");
		expectPerk(helper, manager, denied, 3);

		leave(admin);
		leave(denied);
		helper.succeed();
	}

	// ------------------------------------------------------------------ (c) the boots-break trigger

	@GameTest
	public void bootsBreakingOnSoulSandGrantTheirLevel(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		for (int level = 1; level <= 3; level++) {
			ServerPlayer player = join(helper, "sp_break" + level, standOn(helper, Blocks.SOUL_SAND));
			player.setItemSlot(EquipmentSlot.FEET, boots(helper, level, 1));

			damageBoots(player);

			check(helper, player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "the boots did not break");
			expectPerk(helper, manager, player, level);
			leave(player);
		}
		helper.succeed();
	}

	/**
	 * The whole vanilla sequence: worn Soul Speed boots on soul sand get vanilla's own modifier, the
	 * boots break, vanilla drops its modifiers in the break itself (since 26.3) and from the next tick
	 * the perk carries the full bonus alone.
	 */
	@GameTest
	public void wornBootsBreakingHandTheBoostOverToThePerk(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_vanilla", standOn(helper, Blocks.SOUL_SAND));
		player.setItemSlot(EquipmentSlot.FEET, boots(helper, 3, 1));
		player.doTick();

		AttributeModifier vanilla = modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID);
		check(helper, vanilla != null, "vanilla did not put " + PerkManager.VANILLA_ID + " on movement_speed");
		check(helper, Math.abs(vanilla.amount() - SPEED[2]) < VANILLA_EPSILON, "vanilla Soul Speed III is " + vanilla.amount() + ", expected " + SPEED[2]);
		check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.VANILLA_ID) != null,
				"vanilla did not put " + PerkManager.VANILLA_ID + " on movement_efficiency");

		damageBoots(player);

		check(helper, player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "the boots did not break");
		check(helper, manager.getLevel(player) == 3, "perk level after the break is " + manager.getLevel(player) + ", expected 3");
		check(helper, modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID) == null, "vanilla's movement_speed modifier is still there right after the break");
		check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.VANILLA_ID) == null, "vanilla's movement_efficiency modifier is still there right after the break");

		helper.runAfterDelay(1, () -> {
			check(helper, modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID) == null, "vanilla's movement_speed modifier is back");
			check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.VANILLA_ID) == null, "vanilla's movement_efficiency modifier is back");
			expectPerk(helper, manager, player, 3);
			leave(player);
			helper.succeed();
		});
	}

	@GameTest
	public void bootsBreakingOffSoulBlocksGrantNothing(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_stone", standOn(helper, Blocks.STONE));
		player.setItemSlot(EquipmentSlot.FEET, boots(helper, 3, 1));

		damageBoots(player);

		check(helper, player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "the boots did not break");
		expectNoPerk(helper, manager, player);
		leave(player);
		helper.succeed();
	}

	@GameTest
	public void plainBootsBreakingOnSoulSandGrantNothing(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_plain", standOn(helper, Blocks.SOUL_SAND));
		player.setItemSlot(EquipmentSlot.FEET, boots(helper, 0, 1));

		damageBoots(player);

		check(helper, player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "the boots did not break");
		expectNoPerk(helper, manager, player);
		leave(player);
		helper.succeed();
	}

	@GameTest
	public void bootsThatSurviveTheHitGrantNothing(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_intact", standOn(helper, Blocks.SOUL_SAND));
		player.setItemSlot(EquipmentSlot.FEET, boots(helper, 3, 2));

		damageBoots(player);

		check(helper, !player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "the boots broke one hit early");
		expectNoPerk(helper, manager, player);
		leave(player);
		helper.succeed();
	}

	// ------------------------------------------------------------------ the glitch trigger

	/**
	 * The sequence of the old vanilla glitch (MC-311022, fixed in 26.3): Soul Speed boots that are put
	 * on and break before the player's next tick. Vanilla now removes the broken boots' modifiers in
	 * the break itself, so nothing stays stuck; the break still grants the perk.
	 */
	@GameTest
	public void bootsEquippedAsTheyBreakLeaveNoStuckVanillaModifier(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_glitch", standOn(helper, Blocks.SOUL_SAND));
		player.doTick();
		player.setItemSlot(EquipmentSlot.FEET, boots(helper, 2, 1));
		// What a movement packet onto a new block does, between two player ticks.
		EnchantmentHelper.runLocationChangedEffects(helper.getLevel(), player);
		AttributeModifier vanilla = modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID);
		check(helper, vanilla != null, "vanilla did not put " + PerkManager.VANILLA_ID + " on movement_speed");
		check(helper, Math.abs(vanilla.amount() - SPEED[1]) < VANILLA_EPSILON, "vanilla Soul Speed II is " + vanilla.amount() + ", expected " + SPEED[1]);

		damageBoots(player);

		check(helper, player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "the boots did not break");
		check(helper, modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID) == null,
				"vanilla left its movement_speed modifier on the player after the break: the glitch exists on this version");
		check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.VANILLA_ID) == null,
				"vanilla left its movement_efficiency modifier on the player after the break: the glitch exists on this version");
		check(helper, manager.getLevel(player) == 2, "perk level after the break is " + manager.getLevel(player) + ", expected 2");
		player.doTick();

		helper.runAfterDelay(SETTLE_TICKS, () -> {
			check(helper, modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID) == null, "a vanilla movement_speed modifier came back");
			check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.VANILLA_ID) == null, "a vanilla movement_efficiency modifier came back");
			expectPerk(helper, manager, player, 2);
			leave(player);
			helper.succeed();
		});
	}

	/** The state the vanilla glitch leaves behind: vanilla's modifiers on a player without Soul Speed boots. */
	@GameTest
	public void orphanedVanillaModifierBecomesThePerk(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_orphan", standOn(helper, Blocks.STONE));
		player.getAttribute(Attributes.MOVEMENT_SPEED).addTransientModifier(
				new AttributeModifier(PerkManager.VANILLA_ID, SPEED[1], AttributeModifier.Operation.ADD_VALUE));
		player.getAttribute(Attributes.MOVEMENT_EFFICIENCY).addTransientModifier(
				new AttributeModifier(PerkManager.VANILLA_ID, 1.0, AttributeModifier.Operation.ADD_VALUE));

		helper.runAfterDelay(SETTLE_TICKS, () -> {
			check(helper, modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.VANILLA_ID) == null, "the orphaned movement_speed modifier was not cleaned up");
			check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.VANILLA_ID) == null, "the orphaned movement_efficiency modifier was not cleaned up");
			expectPerk(helper, manager, player, 2);
			leave(player);
			helper.succeed();
		});
	}

	// ------------------------------------------------------------------ (d) keeping and losing it

	@GameTest
	public void perkIsLostOnDeath(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_death", standOn(helper, Blocks.STONE));
		manager.grant(player, 3, true, false);
		expectPerk(helper, manager, player, 3);

		player.kill(helper.getLevel());
		check(helper, player.isDeadOrDying(), "the player did not die");
		ServerPlayer respawned = requestRespawn(player);

		check(helper, respawned != player, "respawning did not create a new player entity");
		check(helper, respawned.isAlive(), "the respawned player is not alive");
		expectNoPerk(helper, manager, respawned);
		leave(respawned);
		helper.succeed();
	}

	@GameTest
	public void preferencesSurviveDeath(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_prefs", standOn(helper, Blocks.STONE));
		manager.grant(player, 1, true, false);
		manager.setMessages(player, false);

		player.kill(helper.getLevel());
		ServerPlayer respawned = requestRespawn(player);

		check(helper, respawned != player, "respawning did not create a new player entity");
		check(helper, !PerkFeedback.wantsMessages(respawned), "the messages preference was reset by death");
		expectNoPerk(helper, manager, respawned);
		leave(respawned);
		helper.succeed();
	}

	/**
	 * Leaving the End: vanilla marks the player as having won the game, and the respawn request that
	 * follows the credits copies the living player into a new entity.
	 */
	@GameTest
	public void perkSurvivesLeavingTheEnd(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerPlayer player = join(helper, "sp_end", standOn(helper, Blocks.STONE));
		manager.grant(player, 2, true, false);

		player.wonGame = true;
		ServerPlayer copy = requestRespawn(player);

		check(helper, copy != player, "leaving the End did not create a new player entity");
		expectPerk(helper, manager, copy, 2);
		leave(copy);
		helper.succeed();
	}

	@GameTest
	public void perkSurvivesChangingDimension(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
		check(helper, nether != null, "the game test server has no Nether");
		ServerPlayer player = join(helper, "sp_nether", standOn(helper, Blocks.STONE));
		manager.grant(player, 3, true, false);

		player.teleport(new TeleportTransition(nether, new Vec3(0.5, 200.0, 0.5), Vec3.ZERO, 0.0F, 0.0F, TeleportTransition.DO_NOTHING));

		check(helper, player.level() == nether, "the player is not in the Nether");
		expectPerk(helper, manager, player, 3);
		leave(player);
		helper.succeed();
	}

	@GameTest
	public void perkSurvivesRelog(GameTestHelper helper) {
		PerkManager manager = manager(helper);
		GameProfile profile = new GameProfile(UUID.randomUUID(), "sp_relog");
		Vec3 position = standOn(helper, Blocks.STONE);
		ServerPlayer player = join(helper, profile, position);
		manager.grant(player, 2, true, false);
		leave(player);

		ServerPlayer relogged = join(helper, profile, position);

		check(helper, relogged != player, "logging in again did not create a new player entity");
		expectPerk(helper, manager, relogged, 2);
		leave(relogged);
		helper.succeed();
	}

	// ------------------------------------------------------------------ helpers

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static PerkManager manager(GameTestHelper helper) {
		PerkManager manager = SoulPerk.manager();
		check(helper, manager != null, "SoulPerk did not initialise");
		return manager;
	}

	/** Mixin merges an injector into its target class under a name that ends with the handler's own name. */
	private static boolean hasMergedHandler(Class<?> target, String handler) {
		for (Method method : target.getDeclaredMethods()) {
			if (method.getName().endsWith(handler)) {
				return true;
			}
		}
		return false;
	}

	/** Puts the floor block into the test structure and returns the spot right on top of it. */
	private static Vec3 standOn(GameTestHelper helper, Block floor) {
		helper.setBlock(FLOOR, floor);
		return helper.absoluteVec(new Vec3(FLOOR.getX() + 0.5, FLOOR.getY() + 1.0, FLOOR.getZ() + 0.5));
	}

	private static ServerPlayer join(GameTestHelper helper, String name, Vec3 position) {
		return join(helper, new GameProfile(UUID.randomUUID(), name), position);
	}

	/**
	 * Logs a survival player in the way the server does: a new {@link ServerPlayer} that loads its
	 * saved data (if any) and is placed through the player list. The connection is an embedded
	 * channel nobody reads, as in {@link GameTestHelper#makeMockServerPlayerInLevel()}.
	 */
	private static ServerPlayer join(GameTestHelper helper, GameProfile profile, Vec3 position) {
		ServerLevel level = helper.getLevel();
		MinecraftServer server = level.getServer();
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
		ServerPlayer player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
		server.getPlayerList().loadPlayerData(player.nameAndId())
				.ifPresent(tag -> player.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), tag)));
		player.snapTo(position, 0.0F, 0.0F);
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		// What a client sends once the world is on screen; until then a player cannot be hurt.
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setGameMode(GameType.SURVIVAL);
		return player;
	}

	private static void leave(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	/** The respawn request a client sends from the death screen or after the End credits. */
	private static ServerPlayer requestRespawn(ServerPlayer player) {
		ServerGamePacketListenerImpl connection = player.connection;
		connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
		return connection.player;
	}

	/** A command requirement is typed for a command source, but the game also asks it about parse contexts and entities. */
	@SuppressWarnings("unchecked")
	private static boolean allows(Predicate<CommandSourceStack> requirement, Object subject) {
		return ((Predicate<Object>) (Predicate<?>) requirement).test(subject);
	}

	/** A permission context that carries nothing but a permission level, like a bare parse context. */
	private static PermissionContext levelOnly(PermissionLevel level) {
		return PermissionContext.create(new UUID(0L, 0L), PermissionContext.Type.OTHER, level);
	}

	private static void run(MinecraftServer server, CommandSourceStack source, String command) {
		server.getCommands().performPrefixedCommand(source.withSuppressedOutput(), command);
	}

	/** Diamond boots with the given Soul Speed level (0 for none) and that many hits left before they break. */
	private static ItemStack boots(GameTestHelper helper, int soulSpeedLevel, int hitsLeft) {
		ItemStack boots = new ItemStack(Items.DIAMOND_BOOTS);
		if (soulSpeedLevel > 0) {
			Holder<Enchantment> soulSpeed = helper.getLevel().registryAccess()
					.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SOUL_SPEED);
			boots.enchant(soulSpeed, soulSpeedLevel);
		}
		boots.setDamageValue(boots.getMaxDamage() - hitsLeft);
		return boots;
	}

	/** One point of durability off the worn boots through the call vanilla makes for every armour hit. */
	private static void damageBoots(ServerPlayer player) {
		player.getItemBySlot(EquipmentSlot.FEET).hurtAndBreak(1, player, EquipmentSlot.FEET);
	}

	private static AttributeModifier modifier(ServerPlayer player, Holder<Attribute> attribute, Identifier id) {
		AttributeInstance instance = player.getAttribute(attribute);
		return instance == null ? null : instance.getModifier(id);
	}

	private static void expectPerk(GameTestHelper helper, PerkManager manager, ServerPlayer player, int level) {
		String who = player.getGameProfile().name();
		Integer stored = player.getAttached(PerkAttachments.PERK);
		check(helper, stored != null && stored == level, who + ": stored perk level is " + stored + ", expected " + level);
		check(helper, manager.getLevel(player) == level, who + ": perk level is " + manager.getLevel(player) + ", expected " + level);

		AttributeModifier speed = modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.PERK_ID);
		check(helper, speed != null, who + ": no " + PerkManager.PERK_ID + " modifier on movement_speed");
		check(helper, speed.operation() == AttributeModifier.Operation.ADD_VALUE, who + ": movement_speed modifier is " + speed.operation());
		check(helper, Math.abs(speed.amount() - SPEED[level - 1]) < EPSILON,
				who + ": movement_speed bonus is " + speed.amount() + ", expected " + SPEED[level - 1]);

		AttributeModifier efficiency = modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.PERK_ID);
		check(helper, efficiency != null, who + ": no " + PerkManager.PERK_ID + " modifier on movement_efficiency");
		check(helper, Math.abs(efficiency.amount() - 1.0) < EPSILON, who + ": movement_efficiency bonus is " + efficiency.amount() + ", expected 1.0");
	}

	private static void expectNoPerk(GameTestHelper helper, PerkManager manager, ServerPlayer player) {
		String who = player.getGameProfile().name();
		check(helper, !player.hasAttached(PerkAttachments.PERK), who + ": a perk level is stored");
		check(helper, manager.getLevel(player) == 0, who + ": perk level is " + manager.getLevel(player) + ", expected none");
		check(helper, modifier(player, Attributes.MOVEMENT_SPEED, PerkManager.PERK_ID) == null, who + ": " + PerkManager.PERK_ID + " is on movement_speed");
		check(helper, modifier(player, Attributes.MOVEMENT_EFFICIENCY, PerkManager.PERK_ID) == null, who + ": " + PerkManager.PERK_ID + " is on movement_efficiency");
	}
}
