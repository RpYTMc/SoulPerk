package rp.soulperk;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;

/** /soulperk command tree (Fabric Command API v2 + brigadier). All text is literal. */
public final class SoulPerkCommand {
	private SoulPerkCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher, PerkManager manager) {
		dispatcher.register(Commands.literal("soulperk")
				.requires(PermissionGate.use().or(PermissionGate.admin()))
				.executes(ctx -> status(ctx, manager))
				.then(Commands.literal("messages")
						.requires(PermissionGate.use())
						.then(Commands.literal("on").executes(ctx -> setMessages(ctx, manager, true)))
						.then(Commands.literal("off").executes(ctx -> setMessages(ctx, manager, false))))
				.then(Commands.literal("remove")
						.requires(PermissionGate.use())
						.executes(ctx -> removeSelf(ctx, manager)))
				.then(Commands.literal("admin")
						.requires(PermissionGate.admin())
						.then(Commands.literal("give")
								.then(Commands.argument("player", EntityArgument.player())
										.executes(ctx -> give(ctx, manager, PerkMath.MAX_LEVEL))
										.then(Commands.argument("level", IntegerArgumentType.integer(PerkMath.MIN_LEVEL, PerkMath.MAX_LEVEL))
												.executes(ctx -> give(ctx, manager, IntegerArgumentType.getInteger(ctx, "level"))))))
						.then(Commands.literal("remove")
								.then(Commands.argument("player", EntityArgument.player())
										.executes(ctx -> adminRemove(ctx, manager))))
						.then(Commands.literal("check")
								.then(Commands.argument("player", EntityArgument.player())
										.executes(ctx -> check(ctx, manager))))
						.then(Commands.literal("reload")
								.executes(ctx -> reload(ctx, manager)))));
	}

	private static String describe(int level) {
		return level > 0 ? PerkMath.roman(level) : "none";
	}

	private static int status(CommandContext<CommandSourceStack> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		int level = manager.getLevel(player);
		ctx.getSource().sendSuccess(() -> Component.literal("Soul Speed perk: " + describe(level))
				.withStyle(level > 0 ? ChatFormatting.AQUA : ChatFormatting.GRAY), false);
		return level;
	}

	private static int setMessages(CommandContext<CommandSourceStack> ctx, PerkManager manager, boolean enabled) throws CommandSyntaxException {
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		manager.setMessages(player, enabled);
		ctx.getSource().sendSuccess(() -> Component.literal("Soul Speed perk messages " + (enabled ? "on" : "off"))
				.withStyle(ChatFormatting.GRAY), false);
		return 1;
	}

	private static int removeSelf(CommandContext<CommandSourceStack> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		boolean had = manager.removePerk(player);
		if (!had) {
			ctx.getSource().sendFailure(Component.literal("You do not have the Soul Speed perk"));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal(manager.config().removedMessage()).withStyle(ChatFormatting.YELLOW), false);
		return 1;
	}

	private static int give(CommandContext<CommandSourceStack> ctx, PerkManager manager, int level) throws CommandSyntaxException {
		ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
		String name = target.getName().getString();
		if (!target.isAlive()) {
			// The attachment is dropped on respawn (not copyOnDeath); granting now would only produce a spurious "lost".
			ctx.getSource().sendFailure(Component.literal(name + " is dead; wait until they respawn"));
			return 0;
		}
		PerkManager.GrantResult result = manager.grant(target, level, true, true);
		if (result == PerkManager.GrantResult.UNCHANGED) {
			ctx.getSource().sendSuccess(() -> Component.literal(name + " already has Soul Speed perk " + PerkMath.roman(level))
					.withStyle(ChatFormatting.GRAY), false);
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Gave Soul Speed perk " + PerkMath.roman(level) + " to " + name)
				.withStyle(ChatFormatting.GREEN), true);
		return 1;
	}

	private static int adminRemove(CommandContext<CommandSourceStack> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
		String name = target.getName().getString();
		boolean had = manager.removePerk(target);
		if (!had) {
			ctx.getSource().sendFailure(Component.literal(name + " does not have the Soul Speed perk"));
			return 0;
		}
		if (ctx.getSource().getEntity() != target) {
			PerkFeedback.chat(target, manager.config().removedMessage(), ChatFormatting.YELLOW);
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Removed Soul Speed perk from " + name).withStyle(ChatFormatting.YELLOW), true);
		return 1;
	}

	private static int check(CommandContext<CommandSourceStack> ctx, PerkManager manager) throws CommandSyntaxException {
		ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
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
		ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GRAY), false);
		return status.level();
	}

	private static int reload(CommandContext<CommandSourceStack> ctx, PerkManager manager) {
		PerkConfig cfg;
		try {
			cfg = PerkConfig.loadOrThrow();
		} catch (IOException | RuntimeException e) {
			SoulPerk.LOGGER.error("Failed to reload {}; keeping current config", PerkConfig.path(), e);
			ctx.getSource().sendFailure(Component.literal("Failed to read config/" + PerkConfig.path().getFileName() + ": "
					+ PerkConfig.describe(e) + " - keeping current config"));
			return 0;
		}
		manager.setConfig(cfg);
		ctx.getSource().sendSuccess(() -> Component.literal("SoulPerk config reloaded").withStyle(ChatFormatting.GREEN), true);
		return 1;
	}
}
