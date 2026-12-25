package tf.tuff.viaentities;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerQuitEvent;

import tf.tuff.TuffX;
import tf.tuff.base.SubPluginBase;
import tf.tuff.util.SchedulerCompat;

public final class ViaEntitiesPlugin extends SubPluginBase {

	public static final String CLIENTBOUND_CHANNEL = "viaentities:data";
	public static final String SERVERBOUND_CHANNEL = "entities:handshake";
	private static final int MAX_INJECTION_ATTEMPTS = 3;
	private static final long INJECTION_RETRY_TICKS = 20L;

	public final Set<UUID> viaEntitiesEnabledPlayers = ConcurrentHashMap.newKeySet();
	private final Map<UUID, PendingSession> suspendedPlayers = new ConcurrentHashMap<>();

	private static final class PendingSession {
		final WeakReference<Player> player;
		EntityInjector injector;
		int attempts;
		boolean inFlight;
		boolean retryScheduled;

		PendingSession(Player player) {
			this.player = new WeakReference<>(player);
		}
	}

	static ViaEntitiesPlugin instance;

	public volatile EntityMappingManager entityMappingManager = null;
	private volatile EntityInjector entityInjector;
	private int maxDistance = -1;

	public ViaEntitiesPlugin(TuffX plugin) {
		super(plugin, "ViaEntities");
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
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (viaEntitiesEnabledPlayers.contains(player.getUniqueId()))
				suspendedPlayers.put(player.getUniqueId(), new PendingSession(player));
		}
		super.reload();
		restorePendingPlayers();
	}

	@Override
	public synchronized void onTuffXEnable() {
		instance = this;
		// Track quits while disabled so re-enabling cannot restore disconnected sessions.
		plugin.getServer().getPluginManager().registerEvents(this, plugin);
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
		restorePendingPlayers();
	}

	private void restorePendingPlayers() {
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			PendingSession suspended = suspendedPlayers.get(player.getUniqueId());
			if (suspended != null && suspended.player.get() == player && player.isOnline())
				startInjection(player, suspended);
		}
	}

	@Override
	protected void onDisable() {
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (viaEntitiesEnabledPlayers.contains(player.getUniqueId()))
				suspendedPlayers.put(player.getUniqueId(), new PendingSession(player));
			PendingSession suspended = suspendedPlayers.get(player.getUniqueId());
			if (suspended != null && suspended.player.get() == player && entityInjector != null)
				entityInjector.eject(player);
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
			HandlerList.unregisterAll(this);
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
			PendingSession pending = suspendedPlayers.get(player.getUniqueId());
			if (pending == null || pending.player.get() != player) {
				pending = new PendingSession(player);
				suspendedPlayers.put(player.getUniqueId(), pending);
			}
			startInjection(player, pending);
		}
	}

	private void startInjection(Player player, PendingSession pending) {
		EntityInjector injector = entityInjector;
		if (!isEnabled() || injector == null || suspendedPlayers.get(player.getUniqueId()) != pending
				|| pending.player.get() != player || !player.isOnline()) return;
		if (pending.injector != injector) {
			pending.injector = injector;
			pending.attempts = 0;
			pending.inFlight = false;
			pending.retryScheduled = false;
		}
		if (pending.inFlight || pending.retryScheduled) return;
		if (pending.attempts >= MAX_INJECTION_ATTEMPTS) pending.attempts = 0;
		pending.inFlight = true;
		pending.attempts++;
		injector.injectAsync(player).whenComplete((ignored, error) -> finishInjection(player, pending, injector, error));
	}

	private synchronized void finishInjection(Player player, PendingSession pending, EntityInjector injector, Throwable error) {
		if (!isEnabled() || entityInjector != injector || suspendedPlayers.get(player.getUniqueId()) != pending
				|| pending.player.get() != player || !player.isOnline()) return;
		pending.inFlight = false;
		if (error == null) {
			try {
				sendPaletteToClient(player);
				viaEntitiesEnabledPlayers.add(player.getUniqueId());
				injector.onPostInject(player);
				suspendedPlayers.remove(player.getUniqueId(), pending);
				return;
			} catch (RuntimeException e) {
				viaEntitiesEnabledPlayers.remove(player.getUniqueId());
				error = e;
			}
		}
		log(Level.WARNING, "Failed to install ViaEntities handler for " + player.getName()
				+ " (attempt " + pending.attempts + "/" + MAX_INJECTION_ATTEMPTS + ").", error);
		if (pending.attempts < MAX_INJECTION_ATTEMPTS) {
			pending.retryScheduled = true;
			try {
				SchedulerCompat.runEntityLater(player, plugin, () -> retryInjection(player, pending, injector), INJECTION_RETRY_TICKS);
			} catch (RuntimeException e) {
				pending.retryScheduled = false;
				log(Level.WARNING, "Failed to schedule ViaEntities handler retry for " + player.getName(), e);
			}
		} else {
			log(Level.WARNING, "ViaEntities handler retries exhausted for " + player.getName()
					+ "; another handshake or plugin reload will retry.");
		}
	}

	private synchronized void retryInjection(Player player, PendingSession pending, EntityInjector injector) {
		if (entityInjector != injector || suspendedPlayers.get(player.getUniqueId()) != pending
				|| pending.injector != injector) return;
		pending.retryScheduled = false;
		startInjection(player, pending);
	}

	private void sendPaletteToClient(Player player) {
		com.google.common.io.ByteArrayDataOutput out = com.google.common.io.ByteStreams.newDataOutput();
		out.writeUTF("INIT_PALETTE");

		java.util.List<String> palette = entityMappingManager.getAllModernEntities();
		out.writeInt(palette.size());

		for (String entityType : palette) {
			out.writeUTF(entityType);
		}

		sendClientMessage(player, entityMappingManager, out.toByteArray());
	}

	void sendClientMessage(Player player, EntityMappingManager mappings, byte[] payload) {
		SchedulerCompat.runEntity(player, plugin, () -> {
			synchronized (this) {
				if (!isEnabled() || entityMappingManager != mappings || !isPlayerEnabled(player.getUniqueId())) return;
				SchedulerCompat.sendPluginMessageNow(player, CLIENTBOUND_CHANNEL, payload);
			}
		});
	}

	@EventHandler
	public synchronized void onPlayerQuit(PlayerQuitEvent event) {
		if (entityInjector != null) entityInjector.eject(event.getPlayer());
		viaEntitiesEnabledPlayers.remove(event.getPlayer().getUniqueId());
		PendingSession pending = suspendedPlayers.get(event.getPlayer().getUniqueId());
		if (pending != null && pending.player.get() == event.getPlayer())
			suspendedPlayers.remove(event.getPlayer().getUniqueId(), pending);
	}

	public boolean isPlayerEnabled(UUID playerId) {
		return viaEntitiesEnabledPlayers.contains(playerId);
	}

	public void setPlayerEnabled(UUID playerId, boolean enabled) {
		if (enabled) viaEntitiesEnabledPlayers.add(playerId);
		else viaEntitiesEnabledPlayers.remove(playerId);
	}

	public EntityInjector getEntityInjector() {
		return entityInjector;
	}
}
