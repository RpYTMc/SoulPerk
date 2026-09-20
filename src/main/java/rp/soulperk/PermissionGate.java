package rp.soulperk;

import me.lucko.fabric.api.permissions.v0.Permissions;
import net.minecraft.command.permission.PermissionLevel;
import net.minecraft.server.command.ServerCommandSource;

import java.util.function.Predicate;

/**
 * The only class that references the permissions API (jar-in-jarred fabric-permissions-api 0.6.1).
 * Without a provider (LuckPerms etc.) the checks fall back to the given defaults.
 */
public final class PermissionGate {
	public static final String USE = "soulperk.use";
	public static final String ADMIN = "soulperk.admin";

	private PermissionGate() {
	}

	/** Player commands: allowed for everyone unless a provider says otherwise. */
	public static Predicate<ServerCommandSource> use() {
		return Permissions.require(USE, true);
	}

	/** Admin commands: op level 2 (gamemasters) unless a provider says otherwise. */
	public static Predicate<ServerCommandSource> admin() {
		return Permissions.require(ADMIN, PermissionLevel.GAMEMASTERS);
	}
}
