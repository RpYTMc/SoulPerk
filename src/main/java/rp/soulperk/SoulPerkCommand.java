package rp.soulperk;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.io.IOException;

/** /soulperk command tree (Fabric Command API v2 + brigadier). All text is literal. */
public final class SoulPerkCommand {
	private SoulPerkCommand() {
	}

	public static void register(CommandDispatcher<ServerCommandSource> dispatcher, PerkManager manager) {
		dispatcher.register(CommandManager.literal("soulperk")
				.requires(PermissionGate.use().or(PermissionGate.admin()))
				.executes(ctx -> status(ctx, manager))
				.then(CommandManager.literal("messages")
						.requires(PermissionGate.use())
						.then(CommandManager.literal("on").executes(ctx -> setMessages(ctx, manager, true)))
						.then(CommandManager.literal("off").executes(ctx -> setMessages(ctx, manager, false))))
				.then(CommandManager.literal("remove")
						.requires(PermissionGate.use())
						.executes(ctx -> removeSelf(ctx, manager)))
				.then(CommandManager.literal("admin")
						.requires(PermissionGate.admin())
						.then(CommandManager.literal("give")
								.then(CommandManager.argument("player", EntityArgumentType.player())
										.executes(ctx -> give(ctx, manager, PerkMath.MAX_LEVEL))
										.then(CommandManager.argument("level", IntegerArgumentType.integer(PerkMath.MIN_LEVEL, PerkMath.MAX_LEVEL))
												.executes(ctx -> give(ctx, manager, IntegerArgumentType.getInteger(ctx, "level"))))))
						.then(CommandManager.literal("remove")
								.then(CommandManager.argument("player", EntityArgumentType.player())
										.executes(ctx -> adminRemove(ctx, manager))))
						.then(CommandManager.literal("check")
								.then(CommandManager.argument("player", EntityArgumentType.player())
										.executes(ctx -> check(ctx, manager))))
						.then(CommandManager.literal("reload")
								.executes(ctx -> reload(ctx, manager)))));
	}

	private static String describe(int level) {
		return level > 0 ? PerkMath.roman(level) : "none";
	}

	private static int status(CommandContext<ServerCommandSource> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
		int level = manager.getLevel(player);
		ctx.getSource().sendFeedback(() -> Text.literal("Soul Speed perk: " + describe(level))
				.formatted(level > 0 ? Formatting.AQUA : Formatting.GRAY), false);
		return level;
	}

	private static int setMessages(CommandContext<ServerCommandSource> ctx, PerkManager manager, boolean enabled) throws CommandSyntaxException {
		ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
		manager.setMessages(player, enabled);
		ctx.getSource().sendFeedback(() -> Text.literal("Soul Speed perk messages " + (enabled ? "on" : "off"))
				.formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int removeSelf(CommandContext<ServerCommandSource> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
		boolean had = manager.removePerk(player);
		if (!had) {
			ctx.getSource().sendError(Text.literal("You do not have the Soul Speed perk"));
			return 0;
		}
		ctx.getSource().sendFeedback(() -> Text.literal(manager.config().removedMessage()).formatted(Formatting.YELLOW), false);
		return 1;
	}

	private static int give(CommandContext<ServerCommandSource> ctx, PerkManager manager, int level) throws CommandSyntaxException {
		ServerPlayerEntity target = EntityArgumentType.getPlayer(ctx, "player");
		String name = target.getName().getString();
		if (!target.isAlive()) {
			// The attachment is dropped on respawn (not copyOnDeath); granting now would only produce a spurious "lost".
			ctx.getSource().sendError(Text.literal(name + " is dead; wait until they respawn"));
			return 0;
		}
		PerkManager.GrantResult result = manager.grant(target, level, true, true);
		if (result == PerkManager.GrantResult.UNCHANGED) {
			ctx.getSource().sendFeedback(() -> Text.literal(name + " already has Soul Speed perk " + PerkMath.roman(level))
					.formatted(Formatting.GRAY), false);
			return 0;
		}
		ctx.getSource().sendFeedback(() -> Text.literal("Gave Soul Speed perk " + PerkMath.roman(level) + " to " + name)
				.formatted(Formatting.GREEN), true);
		return 1;
	}

	private static int adminRemove(CommandContext<ServerCommandSource> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayerEntity target = EntityArgumentType.getPlayer(ctx, "player");
		String name = target.getName().getString();
		boolean had = manager.removePerk(target);
		if (!had) {
			ctx.getSource().sendError(Text.literal(name + " does not have the Soul Speed perk"));
			return 0;
		}
		if (ctx.getSource().getEntity() != target) {
			PerkFeedback.chat(target, manager.config().removedMessage(), Formatting.YELLOW);
		}
		ctx.getSource().sendFeedback(() -> Text.literal("Removed Soul Speed perk from " + name).formatted(Formatting.YELLOW), true);
		return 1;
	}

	private static int check(CommandContext<ServerCommandSource> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayerEntity target = EntityArgumentType.getPlayer(ctx, "player");
		PerkManager.Status status = manager.status(target);
		String name = target.getName().getString();
		StringBuilder sb = new StringBuilder(name).append(": Soul Speed perk ").append(describe(status.level()));
		if (status.level() > 0) {
			if (status.pausedByVanilla()) {
				sb.append(" (paused by vanilla Soul Speed boots");
				if (status.speedApplied()) {
					sb.append(", extra +").append(String.format("%.4f", status.speedValue()));
				}
				sb.append(')');
			} else if (status.speedApplied()) {
				sb.append(" (applied: speed +").append(String.format("%.4f", status.speedValue()))
						.append(", efficiency ").append(status.efficiencyApplied() ? "on" : "off");
				if (status.stackingWithVanilla()) {
					sb.append(", stacking with vanilla boots");
				}
				sb.append(')');
			} else {
				sb.append(" (modifiers NOT applied)");
			}
		}
		if (status.vanillaOrphan()) {
			sb.append(" [orphaned vanilla modifier present]");
		}
		String text = sb.toString();
		ctx.getSource().sendFeedback(() -> Text.literal(text).formatted(Formatting.GRAY), false);
		return status.level();
	}

	private static int reload(CommandContext<ServerCommandSource> ctx, PerkManager manager) {
		PerkConfig cfg;
		try {
			cfg = PerkConfig.loadOrThrow();
		} catch (IOException | RuntimeException e) {
			SoulPerk.LOGGER.error("Failed to reload {}; keeping current config", PerkConfig.path(), e);
			ctx.getSource().sendError(Text.literal("Failed to read config/" + PerkConfig.path().getFileName() + ": "
					+ PerkConfig.describe(e) + " - keeping current config"));
			return 0;
		}
		manager.setConfig(cfg);
		ctx.getSource().sendFeedback(() -> Text.literal("SoulPerk config reloaded").formatted(Formatting.GREEN), true);
		return 1;
	}
}
