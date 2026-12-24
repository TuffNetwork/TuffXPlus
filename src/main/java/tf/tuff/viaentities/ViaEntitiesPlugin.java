package tf.tuff.viaentities;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import tf.tuff.TuffX;
import tf.tuff.base.SubPluginBase;
import tf.tuff.util.SchedulerCompat;

public final class ViaEntitiesPlugin extends SubPluginBase {

	public static final String CLIENTBOUND_CHANNEL = "viaentities:data";
	public static final String SERVERBOUND_CHANNEL = "entities:handshake";

	public final Set<UUID> viaEntitiesEnabledPlayers = ConcurrentHashMap.newKeySet();
	private final Map<UUID, WeakReference<Player>> suspendedPlayers = new ConcurrentHashMap<>();
	private final Listener suspendedSessionListener = new Listener() {
		@EventHandler
		public void onPlayerQuit(PlayerQuitEvent event) {
			synchronized (ViaEntitiesPlugin.this) {
				WeakReference<Player> suspended = suspendedPlayers.get(event.getPlayer().getUniqueId());
				if (suspended != null && suspended.get() == event.getPlayer()) {
					suspendedPlayers.remove(event.getPlayer().getUniqueId(), suspended);
				}
			}
		}
	};

	static ViaEntitiesPlugin instance;

	public EntityMappingManager entityMappingManager = null;
	private EntityInjector entityInjector;
	private int maxDistance = -1;

	public ViaEntitiesPlugin(TuffX plugin) {
		super(plugin, "ViaEntities");
		setListener(this);
		setClientBoundChannel(CLIENTBOUND_CHANNEL);
		setServerBoundChannel(SERVERBOUND_CHANNEL);
	}

	@Override
	protected void loadConfig() {
		setEnabled(plugin.getConfig().getBoolean("viaentities.viaentities-enabled"));
		setDebug(plugin.getConfig().getBoolean("viaentities.debug"));
		maxDistance = plugin.getConfig().getInt("viaentities.max-distance");
	}

	@Override
	protected synchronized void reload() {
		Set<UUID> previouslyEnabledPlayers = new HashSet<>(viaEntitiesEnabledPlayers);
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (previouslyEnabledPlayers.contains(player.getUniqueId())) {
				entityInjector.eject(player);
			}
		}

		super.reload();

		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (!previouslyEnabledPlayers.contains(player.getUniqueId())) continue;
			setPlayerEnabled(player.getUniqueId(), true);
			entityInjector.inject(player);
			sendPaletteToClient(player);
		}
	}

	@Override
	public void onTuffXEnable() {
		instance = this;
		plugin.getServer().getPluginManager().registerEvents(suspendedSessionListener, plugin);
		super.onTuffXEnable();
	}

	@Override
	public synchronized void onTuffXReload() {
		super.onTuffXReload();
	}

	@Override
	protected void startup() {
		entityMappingManager = new EntityMappingManager();
		entityInjector = new EntityInjector(this);
	}

	@Override
	protected void onEnable() {
		info("ViaEntities enabled with " + entityMappingManager.getModernEntityCount() + " modern entities");
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			WeakReference<Player> suspended = suspendedPlayers.get(player.getUniqueId());
			if (suspended != null && suspended.get() == player && player.isOnline()) {
				viaEntitiesEnabledPlayers.add(player.getUniqueId());
			}
			if (!viaEntitiesEnabledPlayers.contains(player.getUniqueId())) continue;
			entityInjector.inject(player);
			sendPaletteToClient(player);
		}
		suspendedPlayers.clear();
	}

	@Override
	protected void onDisable() {
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (viaEntitiesEnabledPlayers.contains(player.getUniqueId()) && entityInjector != null) {
				suspendedPlayers.put(player.getUniqueId(), new WeakReference<>(player));
				entityInjector.eject(player);
			}
		}
	}

	@Override
	protected void shutdown() {
		entityMappingManager = null;
		entityInjector = null;
		viaEntitiesEnabledPlayers.clear();
	}

	@Override
	public synchronized void onTuffXDisable() {
		try {
			super.onTuffXDisable();
		} finally {
			HandlerList.unregisterAll(suspendedSessionListener);
			viaEntitiesEnabledPlayers.clear();
			suspendedPlayers.clear();
		}
	}

	public int getMaxDistance() {
		return maxDistance;
	}

	@Override
	public synchronized void onPluginMessageReceived(String channel, Player player, byte[] message) {
		if (player == null || !player.isOnline() || !SERVERBOUND_CHANNEL.equals(channel) || !isEnabled()) return;
		if (!isPlayerEnabled(player.getUniqueId())) {
			debug("Received handshake from " + player.getName());
			setPlayerEnabled(player.getUniqueId(), true);
			entityInjector.inject(player);
			sendPaletteToClient(player);
			debug("Sent palette with " + entityMappingManager.getModernEntityCount() + " entities to " + player.getName());
		}
	}

	private void sendPaletteToClient(Player player) {
		com.google.common.io.ByteArrayDataOutput out = com.google.common.io.ByteStreams.newDataOutput();
		out.writeUTF("INIT_PALETTE");

		java.util.List<String> palette = entityMappingManager.getAllModernEntities();
		out.writeInt(palette.size());

		for (String entityType : palette) {
			out.writeUTF(entityType);
		}

		SchedulerCompat.sendPluginMessage(plugin, player, CLIENTBOUND_CHANNEL, out.toByteArray());
	}

	@EventHandler
	public synchronized void onPlayerQuit(PlayerQuitEvent event) {
		if (entityInjector != null) entityInjector.eject(event.getPlayer());
		viaEntitiesEnabledPlayers.remove(event.getPlayer().getUniqueId());
	}

	public boolean isPlayerEnabled(UUID playerId) {
		return viaEntitiesEnabledPlayers.contains(playerId);
	}

	public void setPlayerEnabled(UUID playerId, boolean enabled) {
		if (enabled) {
			viaEntitiesEnabledPlayers.add(playerId);
		} else {
			viaEntitiesEnabledPlayers.remove(playerId);
		}
	}

	public EntityInjector getEntityInjector() {
		return entityInjector;
	}
}
