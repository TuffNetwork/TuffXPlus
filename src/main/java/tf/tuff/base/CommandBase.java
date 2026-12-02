package tf.tuff.base;

import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;

import tf.tuff.TuffX;

public abstract class CommandBase implements CommandExecutor, TabCompleter {
    protected final TuffX tuffx;

    public CommandBase(String command, TuffX tuffx) {
        this.tuffx = tuffx;
		PluginCommand cmd = tuffx.getCommand(command);
        cmd.setExecutor(this);
        cmd.setTabCompleter(this);
    }

}
