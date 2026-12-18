package rp.soulperk;

import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.entity.Entity;

import java.util.function.Predicate;

/**
 * The only class that references the permissions API (jar-in-jarred fabric-permissions-api 0.7.2).
 * Without a provider (LuckPerms etc.) the checks fall back to the given defaults.
 *
 * <p>Since Minecraft 26.4 a command requirement has to be one of the game's own permission checks
 * or a Fabric API permission predicate; a plain predicate such as {@code Permissions.require} makes
 * the server refuse to load its commands. So each check is wrapped in a Fabric API predicate and
 * still asks the permissions API for the same node with the same default.
 */
public final class PermissionGate {
	public static final String USE = "soulperk.use";
	public static final String ADMIN = "soulperk.admin";

	private PermissionGate() {
	}

	/** Player commands: allowed for everyone unless a provider says otherwise. */
	public static Predicate<CommandSourceStack> use() {
		return PermissionPredicates.custom(PermissionGate::canUse, true);
	}

	/** Admin commands: op level 2 (gamemasters) unless a provider says otherwise. */
	public static Predicate<CommandSourceStack> admin() {
		return PermissionPredicates.custom(PermissionGate::isAdmin, false);
	}

	/** The root command: whoever passes {@link #use()} or {@link #admin()}. */
	public static Predicate<CommandSourceStack> useOrAdmin() {
		return PermissionPredicates.custom(context -> canUse(context) || isAdmin(context), true);
	}

	/** Asks for the command source when there is one, else for the entity; a bare parse context only has its level. */
	private static boolean canUse(PermissionContext context) {
		CommandSourceStack source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
		if (source != null) {
			return Permissions.check(source, USE, true);
		}
		Entity entity = context.get(PermissionContext.ENTITY);
		if (entity != null) {
			return Permissions.check(entity, USE, true);
		}
		return true;
	}

	/** As {@link #canUse}, with op level 2 as the default. */
	private static boolean isAdmin(PermissionContext context) {
		CommandSourceStack source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
		if (source != null) {
			return Permissions.check(source, ADMIN, PermissionLevel.GAMEMASTERS);
		}
		Entity entity = context.get(PermissionContext.ENTITY);
		if (entity != null) {
			return Permissions.check(entity, ADMIN, PermissionLevel.GAMEMASTERS);
		}
		return context.permissionLevel().isEqualOrHigherThan(PermissionLevel.GAMEMASTERS);
	}
}
