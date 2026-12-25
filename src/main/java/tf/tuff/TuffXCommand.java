package tf.tuff;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;

import tf.tuff.base.CommandBase;

public class TuffXCommand extends CommandBase {

    public TuffXCommand(TuffX plugin) {
        super("tuffx", plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0) {
			if ("reload".equalsIgnoreCase(args[0])) {
				if (!(sender instanceof Player)) {
					tuffx.reloadTuffX();
				} else {
					Player player = (Player) sender;
					if (!player.hasPermission("tuffx.reload")) {
						player.sendMessage("§cYou do not have permission to use this command.");
						return false;
					}
					tuffx.reloadTuffX();
					player.sendMessage("TuffX reloaded.");
				}
			}
		}
		return true;
    }

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
		List<String> completions = new ArrayList<>();
		if (args.length == 1) {
			List<String> subcommands = new ArrayList<>();
			if (!(sender instanceof Player) || ((Player)sender).hasPermission("tuffx.reload")) subcommands.add("reload");
			StringUtil.copyPartialMatches(args[0], subcommands, completions);
		}

		return completions;
	}
}
