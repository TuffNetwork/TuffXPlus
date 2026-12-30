package tf.tuff;

import java.io.File;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.java.JavaPluginLoader;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import tf.tuff.netty.ChunkInjector;
import tf.tuff.tuffactions.TuffActions;
import tf.tuff.util.SchedulerCompat;
import tf.tuff.viablocks.ViaBlocksPlugin;
import tf.tuff.viaentities.ViaEntitiesPlugin;
import tf.tuff.y0.Y0Plugin;

public class TuffX extends JavaPlugin {

	public ServerRegistry serverRegistry;

	public Y0Plugin y0Plugin;
	public ViaBlocksPlugin viaBlocksPlugin;
	public TuffActions tuffActions;
	public ViaEntitiesPlugin viaEntitiesPlugin;
	private ChunkInjector chunkInjector;
	private boolean packetEventsEnabled;

	// required by MockBukkit
	public TuffX(JavaPluginLoader loader, PluginDescriptionFile description, File dataFolder, File file) {
		super(loader, description, dataFolder, file);
	}
	public TuffX() { }

	@Override
	public void onLoad() {
		this.y0Plugin = new Y0Plugin(this);
		this.viaBlocksPlugin = new ViaBlocksPlugin(this);
		this.tuffActions = new TuffActions(this);
		this.viaEntitiesPlugin = new ViaEntitiesPlugin(this);

		if (shouldBootstrapPacketEvents()) {
			PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
			PacketEvents.getAPI().getSettings().reEncodeByDefault(false)
					.checkForUpdates(false);
			PacketEvents.getAPI().load();
			packetEventsEnabled = true;
		}
	}

	private void loadConfig() {
		saveDefaultConfig();
		reloadConfig();
		migrateConfig();
		getConfig().options().copyDefaults(true);
		saveConfig();
		reloadConfig();
	}

	private static final String CFG_V = "config-version";
	private void migrateConfig() {
		int version = getConfig().contains(CFG_V, true) ? getConfig().getInt(CFG_V) : 0;
		if (version < 1) {
			if ("wss://api.tuffest.org/ws".equals(getConfig().getString("registry.server-url"))) {
				getConfig().set("registry.server-url", "wss://api.tuffclient.com/ws");
			}
			getConfig().set(CFG_V, 1);
		}
	}

	@Override
	public void onEnable() {
		if (packetEventsEnabled && PacketEvents.getAPI() != null) {
			PacketEvents.getAPI().init();
		} else {
			packetEventsEnabled = false;
		}

		loadConfig();

		getLogger().info(SchedulerCompat.isFolia()
			? "Folia detected. Using region and entity schedulers."
			: "Using standard Bukkit-compatible schedulers.");

		y0Plugin.onTuffXEnable();
		tuffActions.onTuffXEnable();
		viaBlocksPlugin.onTuffXEnable();
		viaEntitiesPlugin.onTuffXEnable();

		new TuffXCommand(this);

		chunkInjector = new ChunkInjector(viaBlocksPlugin.getBlockListener(), y0Plugin);
		viaBlocksPlugin.getBlockListener().setChunkInjector(chunkInjector);
		y0Plugin.setChunkInjector(chunkInjector);

		if (packetEventsEnabled) {
			PacketEvents.getAPI().getEventManager().registerListener(
				new NetworkListener(this), PacketListenerPriority.NORMAL
			);
		}

		setupRegistry();
		lfe();
	}

	private void setupRegistry() {
		if (getConfig().getBoolean("registry.enabled")) {
			String url = getConfig().getString("registry.server-url");
			String ws = getConfig().getString("registry.server");

			if (ws != null && !ws.isEmpty() && !"wss://urserverip.net".equals(ws)) {
				serverRegistry = new ServerRegistry(this, url, ws);
				serverRegistry.connect();
			}
		}
	}

	@Override
	public void onDisable() {
		y0Plugin.onTuffXDisable();
		viaBlocksPlugin.onTuffXDisable();
		tuffActions.onTuffXDisable();
		viaEntitiesPlugin.onTuffXDisable();

		if (serverRegistry != null) {
			serverRegistry.disconnect();
			serverRegistry = null;
		}

		if (packetEventsEnabled && PacketEvents.getAPI() != null) {
			PacketEvents.getAPI().terminate();
		}
		packetEventsEnabled = false;
	}

	private boolean shouldBootstrapPacketEvents() {
		return getServer() == null
			|| !getServer().getClass().getName().startsWith("be.seeseemelk.mockbukkit");
	}

	public void reloadTuffX(){
		loadConfig();

		if (serverRegistry != null) {
			serverRegistry.disconnect();
			serverRegistry = null;
		}

		setupRegistry();

		viaBlocksPlugin.onTuffXReload();
		y0Plugin.onTuffXReload();
		tuffActions.onTuffXReload();
		viaEntitiesPlugin.onTuffXReload();

		getLogger().info("TuffX reloaded.");
	}

	private void lfe() {
		getLogger().info("");
		getLogger().info("████████╗██╗   ██╗███████╗ ███████╗ ██╗  ██╗     ██╗");
		getLogger().info("╚══██╔══╝██║   ██║██╔════╝ ██╔════╝ ╚██╗██╔╝     ██║");
		getLogger().info("   ██║   ██║   ██║██████╗  ██████╗   ╚███╔╝ ████████████╗");
		getLogger().info("   ██║   ██║   ██║██╔═══╝  ██╔═══╝   ██╔██╗ ╚════██╔════╝");
		getLogger().info("   ██║   ╚██████╔╝██║      ██║      ██╔╝╚██╗     ██║");
		getLogger().info("   ╚═╝    ╚═════╝ ╚═╝      ╚═╝      ╚═╝  ╚═╝     ╚═╝");
		getLogger().info("");
		getLogger().info("CREDITS");
		getLogger().info("");
		getLogger().info("Y0 support:");
		getLogger().info("• Below y0 (client + plugin) programmed by Potato (@justatypicalpotato)");
		getLogger().info("• llucasandersen - plugin optimizations");
		getLogger().info("");
		getLogger().info("ViaBlocks:");
		getLogger().info("• ViaBlocks partial plugin and client rewrite by Potato");
		getLogger().info("• llucasandersen (Complex client models and texture fixes,");
		getLogger().info("    optimizations, PacketEvents migration and async safety fixes)");
		getLogger().info("• coleis1op, if ts is driving me crazy, im taking credit");
		getLogger().info("");
		getLogger().info("Other:");
		getLogger().info("• Swimming and creative items programmed by Potato (@justatypicalpotato)");
		getLogger().info("• shaded build, 1.14+ support (before merge) - llucasandersen");
		getLogger().info("• Restrictions - UplandJacob");
		getLogger().info("• Overall plugin merges by Potato");
	}
}
