package tf.tuff.viablocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;

import tf.tuff.TuffX;
import tf.tuff.base.CommandBase;

public class ViaBlocksCommand extends CommandBase {
	private final ViaBlocksPlugin viaBlks;
	ViaBlocksCommand(TuffX tuffx) {
		super("viablocks", tuffx);
		this.viaBlks = tuffx.viaBlocksPlugin;
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (requiresCommandPermission() && !sender.hasPermission("tuffx.viablocks.command")) {
			sender.sendMessage("\u00A7cYou do not have permission to use this command.");
			return true;
		}
		if (!viaBlks.isEnabled()) {
			sender.sendMessage("\u00A7cViaBlocks is currently disabled.");
			return true;
		}
		if (!(sender instanceof Player)) {
			sender.sendMessage("This command can only be executed by a player.");
			return true;
		}
		Player player = (Player) sender;
		if (args.length > 0) {
			if ("get".equalsIgnoreCase(args[0])) {
				if (!player.hasPermission("tuffx.viablocks.command.get")) {
					player.sendMessage("\u00A7cYou do not have permission to use this command.");
					return true;
				}
				viaBlks.getVersionAdapter().giveCustomBlocks(player);
				player.sendMessage("\u00A7aYou have been given a set of custom blocks.");
				return true;
			} else if ("refresh".equalsIgnoreCase(args[0])) {
				if (!player.hasPermission("tuffx.viablocks.command.refresh")) {
					player.sendMessage("\u00A7cYou do not have permission to use this command.");
					return true;
				}
				player.sendMessage("\u00A7aRefreshing modern blocks in your view distance...");
				World world = player.getWorld();
				int viewDistance = viaBlks.getVersionAdapter().getClientViewDistance(player);
				int playerChunkX = player.getLocation().getChunk().getX();
				int playerChunkZ = player.getLocation().getChunk().getZ();
				for (int x = -viewDistance; x <= viewDistance; x++) {
					for (int z = -viewDistance; z <= viewDistance; z++) {
						int chunkX = playerChunkX + x;
						int chunkZ = playerChunkZ + z;
						if (world.isChunkLoaded(chunkX, chunkZ)) {
							viaBlks.getBlockListener().processChunkForSinglePlayer(world.getChunkAt(chunkX, chunkZ), player);
						}
					}
				}
				player.sendMessage("\u00A7aRefresh complete!");
				return true;
			}
		}
		player.sendMessage("\u00A7cInvalid usage. Use: /viablocks <get|refresh>");
		return true;
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
		List<String> completions = new ArrayList<>();
		if (requiresCommandPermission() && !sender.hasPermission("tuffx.viablocks.command")) return completions;
		if (!(sender instanceof Player)) return completions;

		if (args.length == 1) {
			List<String> subcommands = new ArrayList<>();
		
			if (sender.hasPermission("tuffx.viablocks.command.refresh")) subcommands.add("refresh");
			if (sender.hasPermission("tuffx.viablocks.command.get")) subcommands.add("get");

			StringUtil.copyPartialMatches(args[0], subcommands, completions);
		}
		Collections.sort(completions);
		return completions;
	}

	private boolean requiresCommandPermission() {
		return tuffx.getConfig().getBoolean("viablocks.require-command-permission", true);
	}

}
