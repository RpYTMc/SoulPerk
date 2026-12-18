package rp.soulperk;

import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionLevel;

import java.util.function.Predicate;

/**
 * The only class that references a permissions API. Since Minecraft 26.4 a command node only accepts
 * vanilla's or Fabric API's permission checks, so this uses Fabric API's own permission API
 * (fabric-permission-api-v1) instead of the separate fabric-permissions-api. LuckPerms reads the
 * nodes as soulperk.use and soulperk.admin. Without a provider (LuckPerms etc.) the checks fall
 * back to the given defaults.
 */
public final class PermissionGate {
	public static final Identifier USE = Identifier.fromNamespaceAndPath(SoulPerk.MOD_ID, "use");
	public static final Identifier ADMIN = Identifier.fromNamespaceAndPath(SoulPerk.MOD_ID, "admin");

	private PermissionGate() {
	}

	/** Player commands: allowed for everyone unless a provider says otherwise. */
	public static Predicate<CommandSourceStack> use() {
		return PermissionPredicates.require(USE, true);
	}

	/** Admin commands: op level 2 (gamemasters) unless a provider says otherwise. */
	public static Predicate<CommandSourceStack> admin() {
		return PermissionPredicates.require(ADMIN, PermissionLevel.GAMEMASTERS);
	}

	/** The root command: whoever passes {@link #use()} or {@link #admin()}. */
	public static Predicate<CommandSourceStack> useOrAdmin() {
		return PermissionPredicates.custom(
				context -> context.checkPermission(USE, true) || context.checkPermission(ADMIN, PermissionLevel.GAMEMASTERS),
				true);
	}
}
