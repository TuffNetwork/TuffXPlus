package tf.tuff.tuffactions.restrictions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.util.StringUtil;

import tf.tuff.TuffX;
import tf.tuff.base.CommandBase;

public class RestrictionsCommand extends CommandBase {
	private final Restrictions restrictions;

	RestrictionsCommand(Restrictions restrictions, TuffX tuffx) {
		super("restrictions", tuffx);
		this.restrictions = restrictions;
	}
	
	private boolean error(CommandSender sender, String msg) {
		sender.sendMessage("\u00A7c%s".formatted(msg));
		return true;
	}
	private boolean noPermission(CommandSender sender) {
		return error(sender, "You do not have permission to use this command.");
	}
	private boolean invalidUsage(CommandSender sender, String msg) {
		return error(sender, "Invalid usage. %s Use: /restrictions <allow|disallow> <module>".formatted(msg));
	}
	private boolean unknownError(CommandSender sender, Exception e) {
		tuffx.tuffActions.log(Level.SEVERE, "An unknown error occurred while executing a restrictions command", e);
		return error(sender, "An unknown error has occurred. Check server logs.");
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (requiresCommandPermission() && !sender.hasPermission("tuffx.restrictions.command")) return noPermission(sender);
		if (!restrictions.isEnabled()) {
			sender.sendMessage("Restrictions are currently disabled.");
			return true;
		}
		if (args.length == 0) return invalidUsage(sender, "'allow' or 'disallow' required.");

		if ("disallow".equalsIgnoreCase(args[0])) {
			if (!sender.hasPermission("tuffx.restrictions.command.disallow")) return noPermission(sender);
			if (args.length < 2) return invalidUsage(sender, "Module name required.");
			try {
				@SuppressWarnings("unchecked")
				List<String> config = (List<String>)tuffx.getConfig().getList("restrictions.disallow");
				config.add(args[1]);
				tuffx.getConfig().set("restrictions.disallow", config);
				tuffx.saveConfig();
				restrictions.loadConfig();
				restrictions.sendSingleUpdateToAll(args[1]);
			} catch(Exception e) {
				return unknownError(sender, e);
			}
			sender.sendMessage("\u00A7aModule '%s' added to disallow list.".formatted(args[1]));
			return true;
		} else if ("allow".equalsIgnoreCase(args[0])) {
			if (!sender.hasPermission("tuffx.restrictions.command.allow")) return noPermission(sender);
			if (args.length < 2) return invalidUsage(sender, "Module name required.");
			try {
				@SuppressWarnings("unchecked")
				List<String> config = (List<String>)tuffx.getConfig().getList("restrictions.disallow");
				if (!config.contains(args[1])) return error(sender, "Module '%s' not in disallow list. No change.".formatted(args[1]));
				config.remove(args[1]);
				tuffx.getConfig().set("restrictions.disallow", config);
				tuffx.saveConfig();
				restrictions.loadConfig();
				restrictions.sendSingleUpdateToAll(args[1]);
			} catch(Exception e) {
				return unknownError(sender, e);
			}
			sender.sendMessage("\u00A7aModule '%s' removed from disallow list.".formatted(args[1]));
			return true;
		}
		return invalidUsage(sender, "Unknown option.");
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
		List<String> completions = new ArrayList<>();
		if (requiresCommandPermission() && !sender.hasPermission("tuffx.restrictions.command")) return completions;
		if (!restrictions.isEnabled()) return completions;

		if (args.length == 1) {
			List<String> subcommands = new ArrayList<>();

			if (sender.hasPermission("tuffx.restrictions.command.disallow")) subcommands.add("disallow");
			if (sender.hasPermission("tuffx.restrictions.command.allow")) subcommands.add("allow");

			StringUtil.copyPartialMatches(args[0], subcommands, completions);
		} else if (args.length == 2) {
			if ("allow".equalsIgnoreCase(args[0]) && sender.hasPermission("tuffx.restrictions.command.allow")) {
				List<?> configured = tuffx.getConfig().getList("restrictions.disallow");
				if (configured != null) {
					List<String> modules = new ArrayList<>();
					for (Object entry : configured) {
						if (entry instanceof String module) modules.add(module);
					}
					StringUtil.copyPartialMatches(args[1], modules, completions);
				}
			}
		}

		Collections.sort(completions);
		return completions;
	}

	private boolean requiresCommandPermission() {
		return tuffx.getConfig().getBoolean("restrictions.require-command-permission", false);
	}
}
