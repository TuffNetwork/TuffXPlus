package tf.tuff.viablocks;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import tf.tuff.viablocks.version.VersionAdapter;
import tf.tuff.viablocks.version.modern.ModernAdapter;
import tf.tuff.TuffX;
import tf.tuff.base.SubPluginBase;
import tf.tuff.util.SchedulerCompat;

public final class ViaBlocksPlugin extends SubPluginBase {

	public static final String CLIENTBOUND_CHANNEL = "viablocks:data";
	public static final String SERVERBOUND_CHANNEL = "viablocks:handshake";
	public static final String SERVERBOUND_CHANNEL_LEGACY = "viablocks:handshake2";

	static ViaBlocksPlugin instance;

	// Managers
	public final Set<UUID> viaBlocksEnabledPlayers = ConcurrentHashMap.newKeySet();
	public ExecutorService chunkExecutor = null;
	private VersionAdapter versionAdapter = null;
	private PaletteManager paletteManager = null;
	private CustomBlockListener blockListener = null;

	// Configuration
	private File playerDataFile;
	private FileConfiguration playerDataConfig;
	private final Set<UUID> joinedPlayersCache = ConcurrentHashMap.newKeySet();

	private boolean sendWelcomeBook;
	private boolean supportLegacy;
	private long updateBatchDelayTicks = 1L;

	public ViaBlocksPlugin(TuffX plugin){
		super(plugin, "ViaBlocks");
		setClientBoundChannel(CLIENTBOUND_CHANNEL);
		setServerBoundChannel(SERVERBOUND_CHANNEL);
	}

	@Override
	protected void reload() {
		Set<UUID> previouslyEnabledPlayers = ConcurrentHashMap.newKeySet();
		previouslyEnabledPlayers.addAll(viaBlocksEnabledPlayers);

		super.reload();

		if (isEnabled() && blockListener != null) {
			for (Player player : plugin.getServer().getOnlinePlayers()) {
				if (!previouslyEnabledPlayers.contains(player.getUniqueId())) continue;
				setPlayerEnabled(player, true);
				blockListener.onViaBlocksPlayerJoin(player);
			}
		}

		if (blockListener != null) blockListener.clearCache();
	}

	@Override
	public void onTuffXEnable() {
		instance = this;

		this.versionAdapter = new ModernAdapter();
		this.paletteManager = new PaletteManager(this.versionAdapter);
		this.blockListener = new CustomBlockListener(this);
		setListener(blockListener);

		new ViaBlocksCommand(plugin);

		super.onTuffXEnable();
	}

	@Override
	protected void onEnable() {
		if (supportLegacy) plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, SERVERBOUND_CHANNEL_LEGACY, this);
	}

	@Override
	protected void startup() {
		this.chunkExecutor = Executors.newFixedThreadPool(Math.max(1, Runtime.getRuntime().availableProcessors()));
		setupPlayerData();
		this.blockListener.load();
	}

	@Override
    protected void loadConfig() {
		setEnabled(plugin.getConfig().getBoolean("viablocks.viablocks-enabled"));
		setDebug(plugin.getConfig().getBoolean("viablocks.debug"));
		sendWelcomeBook = plugin.getConfig().getBoolean("viablocks.send-welcome-book");

		String mode = plugin.getConfig().getString("viablocks.sync-mode");
		if (mode == null) mode = "normal";
		this.updateBatchDelayTicks = "reduced".equalsIgnoreCase(mode) ? 10L : 1L;
	}

	@Override
	protected void onDisable() {
		if (supportLegacy) plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, SERVERBOUND_CHANNEL_LEGACY);
	}
	@Override
	protected void shutdown() {
		if (chunkExecutor != null) {
			chunkExecutor.shutdownNow();
			chunkExecutor = null;
		}

		viaBlocksEnabledPlayers.clear();
	}
	private void setupPlayerData() {
		playerDataFile = new File(plugin.getDataFolder(), "players.yml");
		if (!playerDataFile.exists()) {
			try {
				playerDataFile.createNewFile();
			} catch (IOException e) {
				severe("Could not create players.yml!");
				e.printStackTrace();
			}
		}
		playerDataConfig = YamlConfiguration.loadConfiguration(playerDataFile);
		joinedPlayersCache.clear();
		for (String uuidStr : playerDataConfig.getStringList("joined-players")) {
			try {
				joinedPlayersCache.add(UUID.fromString(uuidStr));
			} catch (IllegalArgumentException ignored) {
			}
		}
	}
	public boolean hasPlayerJoinedBefore(Player player) {
		return joinedPlayersCache.contains(player.getUniqueId());
	}
	public boolean isFirstJoin(Player player) {
		return !hasPlayerJoinedBefore(player);
	}
	public void markPlayerAsJoined(Player player) {
		UUID uuid = player.getUniqueId();
		if (joinedPlayersCache.add(uuid)) {
			List<String> joinedPlayers = playerDataConfig.getStringList("joined-players");
			joinedPlayers.add(uuid.toString());
			playerDataConfig.set("joined-players", joinedPlayers);
			try {
				playerDataConfig.save(playerDataFile);
			} catch (IOException e) {
				severe("Could not save to players.yml!");
				e.printStackTrace();
			}
		}
	}
	public void sendWelcomeGui(Player player) {
		if (!this.sendWelcomeBook) return;
		ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
		BookMeta meta = (BookMeta) book.getItemMeta();
		if (meta == null) return;
		meta.setTitle("ViaBlocks Information");
		meta.setAuthor("ViaBlocks");
		TextComponent welcome = new TextComponent("Welcome to ViaBlocks!");
		welcome.setColor(ChatColor.DARK_AQUA);
		welcome.setBold(true);
		TextComponent body = new TextComponent("\n\nThis feature is in active development!\n\nIf you find any visual bugs or issues, please report them on our ");
		body.setColor(ChatColor.BLACK);
		TextComponent link = new TextComponent("bug tracker");
		link.setColor(ChatColor.BLUE);
		link.setUnderlined(true);
		link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, "https://github.com/TuffNetwork/Tuff-Client-Builds/issues"));
		link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(new ComponentBuilder("Click to open the bug tracker!").color(ChatColor.GRAY).create())));
		TextComponent disclaimer = new TextComponent("\n\n(Bamboo and kelp are noted.)");
		disclaimer.setColor(ChatColor.DARK_GRAY);
		disclaimer.setItalic(true);
		meta.spigot().addPage(new ComponentBuilder("").append(welcome).append(body).append(link).append(new TextComponent(".")).append(disclaimer).create());
		book.setItemMeta(meta);
		SchedulerCompat.runEntity(player, plugin, () -> player.openBook(book));
	}

	public long getUpdateBatchDelayTicks() {
		return this.updateBatchDelayTicks;
	}

	public boolean isPlayerEnabled(Player player) {
		if (player == null) return false;
		return viaBlocksEnabledPlayers.contains(player.getUniqueId());
	}

	public void setPlayerEnabled(Player player, boolean enabled) {
		if (enabled && isEnabled()) {
			viaBlocksEnabledPlayers.add(player.getUniqueId());
		} else {
			viaBlocksEnabledPlayers.remove(player.getUniqueId());
		}
	}

	public PaletteManager getPaletteManager() {
		return this.paletteManager;
	}
	public VersionAdapter getVersionAdapter() {
		return this.versionAdapter;
	}
	public CustomBlockListener getBlockListener() {
		return this.blockListener;
	}

	@Override
	public void onPluginMessageReceived(String channel, Player player, byte[] message) {
		if (!player.isOnline()) return;
		if (!(SERVERBOUND_CHANNEL.equals(channel) || SERVERBOUND_CHANNEL_LEGACY.equals(channel))) return;
		if (!isEnabled() || blockListener == null) return;
		if (!isPlayerEnabled(player)) {
			debug("Received ViaBlocks handshake from player: " + player.getName() + ". Enabling custom blocks.");
			setPlayerEnabled(player, true);

			blockListener.onViaBlocksPlayerJoin(player);
		}
	}

}
