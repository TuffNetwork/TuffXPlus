package tf.tuff.viaentities;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.injector.ChannelInjector;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.netty.NettyManager;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import io.github.retrooper.packetevents.util.folia.FoliaScheduler;
import io.netty.channel.Channel;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.entity.PlayerMock;
import tf.tuff.TuffX;

class ViaEntitiesPluginTest {
	private ServerMock server;
	private TuffX plugin;
	private EmbeddedChannel channel;
	private AtomicBoolean failInstallation;
	private AtomicInteger installationAttempts;
	private Field viaManagerField;
	private Object previousViaManager;
	private Field entitySchedulerField;
	private Object previousEntityScheduler;

	@BeforeEach
	void setUp() throws Exception {
		server = MockBukkit.mock();
		plugin = MockBukkit.load(TuffX.class);
		entitySchedulerField = FoliaScheduler.class.getDeclaredField("entityScheduler");
		entitySchedulerField.setAccessible(true);
		previousEntityScheduler = entitySchedulerField.get(null);
		entitySchedulerField.set(null, null);
		channel = new EmbeddedChannel();
		failInstallation = new AtomicBoolean();
		installationAttempts = new AtomicInteger();
		ChannelPipeline pipeline = proxy(ChannelPipeline.class, (proxy, method, args) -> {
			if (method.getName().equals("addFirst") || method.getName().equals("addBefore")) {
				installationAttempts.incrementAndGet();
				if (failInstallation.get()) throw new IllegalStateException("Simulated installation failure");
			}
			try {
				return method.invoke(channel.pipeline(), args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		});
		Channel connectionChannel = proxy(Channel.class, (proxy, method, args) -> {
			if (method.getName().equals("pipeline")) return pipeline;
			try {
				return method.invoke(channel, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		});
		Object connection = proxy(Class.forName("com.viaversion.viaversion.api.connection.UserConnection"), (proxy, method, args) -> {
			if (method.getName().equals("getChannel")) return connectionChannel;
			throw new UnsupportedOperationException(method.getName());
		});
		Object api = proxy(Class.forName("com.viaversion.viaversion.api.ViaAPI"), (proxy, method, args) -> {
			if (method.getName().equals("getConnection")) return connection;
			throw new UnsupportedOperationException(method.getName());
		});
		Object platform = proxy(Class.forName("com.viaversion.viaversion.api.platform.ViaPlatform"), (proxy, method, args) -> {
			if (method.getName().equals("getApi")) return api;
			throw new UnsupportedOperationException(method.getName());
		});
		Object manager = proxy(Class.forName("com.viaversion.viaversion.api.ViaManager"), (proxy, method, args) -> {
			if (method.getName().equals("getPlatform")) return platform;
			throw new UnsupportedOperationException(method.getName());
		});
		viaManagerField = Class.forName("com.viaversion.viaversion.api.Via").getDeclaredField("manager");
		viaManagerField.setAccessible(true);
		previousViaManager = viaManagerField.get(null);
		viaManagerField.set(null, manager);
	}

	@AfterEach
	void tearDown() throws Exception {
		server.getScheduler().cancelTasks(plugin);
		MockBukkit.unmock();
		channel.runPendingTasks();
		channel.finishAndReleaseAll();
		viaManagerField.set(null, previousViaManager);
		entitySchedulerField.set(null, previousEntityScheduler);
	}

	@Test
	void handshakeTrackingSurvivesReloadAndTemporaryDisable() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		UUID playerId = player.getUniqueId();

		assertNotNull(viaEntities.entityMappingManager);
		assertDoesNotThrow(() ->
			viaEntities.onPluginMessageReceived(
				ViaEntitiesPlugin.SERVERBOUND_CHANNEL,
				player,
				handshake()));
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(playerId));

		EntityMappingManager mappings = viaEntities.entityMappingManager;
		EntityInjector injector = viaEntities.getEntityInjector();
		Object handler = channel.pipeline().get("viaentities_handler");
		plugin.getConfig().set("viaentities.max-distance", 42);
		assertDoesNotThrow(viaEntities::onTuffXReload);
		assertFalse(viaEntities.isPlayerEnabled(playerId));
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(playerId));
		assertNotSame(mappings, viaEntities.entityMappingManager);
		assertNotSame(injector, viaEntities.getEntityInjector());
		assertNotSame(handler, channel.pipeline().get("viaentities_handler"));
		assertEquals(42, viaEntities.getMaxDistance());

		plugin.getConfig().set("viaentities.viaentities-enabled", false);
		assertDoesNotThrow(viaEntities::onTuffXReload);
		assertFalse(viaEntities.isEnabled());
		assertNull(viaEntities.entityMappingManager);
		assertFalse(viaEntities.isPlayerEnabled(playerId));
		channel.runPendingTasks();

		plugin.getConfig().set("viaentities.viaentities-enabled", true);
		assertDoesNotThrow(viaEntities::onTuffXReload);
		assertTrue(viaEntities.isEnabled());
		assertNotNull(viaEntities.entityMappingManager);
		assertFalse(viaEntities.isPlayerEnabled(playerId));
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(playerId));

		assertDoesNotThrow(() ->
				viaEntities.onPluginMessageReceived(
					ViaEntitiesPlugin.SERVERBOUND_CHANNEL,
					player,
					handshake()));
		assertTrue(viaEntities.isPlayerEnabled(playerId));

		viaEntities.onTuffXDisable();
		assertFalse(viaEntities.isPlayerEnabled(playerId));
	}

	@Test
	void quitWhileDisabledPreventsRestoringSession() throws IOException {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
		channel.runPendingTasks();

		plugin.getConfig().set("viaentities.viaentities-enabled", false);
		viaEntities.onTuffXReload();
		server.getPluginManager().callEvent(new PlayerQuitEvent(player, ""));
		plugin.getConfig().set("viaentities.viaentities-enabled", true);
		viaEntities.onTuffXReload();

		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
	}

	@Test
	void invalidHandshakeDoesNotTrackPlayer() throws IOException {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		UUID playerId = player.getUniqueId();

		viaEntities.onPluginMessageReceived(
			ViaEntitiesPlugin.CLIENTBOUND_CHANNEL,
			player,
			handshake());
		viaEntities.onPluginMessageReceived(
			ViaEntitiesPlugin.SERVERBOUND_CHANNEL,
			null,
			handshake());
		plugin.getConfig().set("viaentities.viaentities-enabled", false);
		viaEntities.onTuffXReload();
		viaEntities.onPluginMessageReceived(
			ViaEntitiesPlugin.SERVERBOUND_CHANNEL,
			player,
			handshake());

		assertFalse(viaEntities.isPlayerEnabled(playerId));
	}

	@Test
	void quitRemovesEnabledPlayer() throws IOException {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		UUID playerId = player.getUniqueId();
		viaEntities.onPluginMessageReceived(
			ViaEntitiesPlugin.SERVERBOUND_CHANNEL,
			player,
			handshake());
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(playerId));

		server.getPluginManager().callEvent(new PlayerQuitEvent(player, ""));

		assertFalse(viaEntities.isPlayerEnabled(playerId));
	}

	@Test
	void handshakeWaitsForReloadTransition() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		byte[] payload = handshake();
		var executor = Executors.newSingleThreadExecutor();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch completed = new CountDownLatch(1);
		try {
			java.util.concurrent.Future<?> future;
			synchronized (viaEntities) {
				future = executor.submit(() -> {
					started.countDown();
					viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, payload);
					completed.countDown();
				});
				assertTrue(started.await(5, TimeUnit.SECONDS));
				assertFalse(completed.await(200, TimeUnit.MILLISECONDS));
				viaEntities.onTuffXReload();
			}
			assertTrue(completed.await(5, TimeUnit.SECONDS));
			future.get(5, TimeUnit.SECONDS);
			channel.runPendingTasks();
			assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void failedReplacementRetriesBeforeRestoringPlayer() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
		server.getScheduler().cancelTasks(plugin);

		failInstallation.set(true);
		viaEntities.onTuffXReload();
		channel.runPendingTasks();
		assertNull(channel.pipeline().get("viaentities_handler"));
		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
		viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
		channel.runPendingTasks();
		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));

		var previousApi = PacketEvents.getAPI();
		PacketEvents.setAPI(SpigotPacketEventsBuilder.buildNoCache(plugin));
		try {
			failInstallation.set(false);
			server.getScheduler().performTicks(20);
			channel.runPendingTasks();
			assertNotNull(channel.pipeline().get("viaentities_handler"));
			assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
		} finally {
			server.getScheduler().cancelTasks(plugin);
			PacketEvents.setAPI(previousApi);
		}
	}

	@Test
	void staleInjectionCannotRestorePlayerAfterDisableAndQuit() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
		viaEntities.onTuffXReload();
		plugin.getConfig().set("viaentities.viaentities-enabled", false);
		viaEntities.onTuffXReload();
		server.getPluginManager().callEvent(new PlayerQuitEvent(player, ""));
		channel.runPendingTasks();

		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
		assertNull(channel.pipeline().get("viaentities_handler"));
		plugin.getConfig().set("viaentities.viaentities-enabled", true);
		viaEntities.onTuffXReload();
		channel.runPendingTasks();
		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
	}

	@Test
	void quitDuringReloadPreventsPendingRestoration() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));

		viaEntities.onTuffXReload();
		server.getPluginManager().callEvent(new PlayerQuitEvent(player, ""));
		channel.runPendingTasks();
		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
		assertNull(channel.pipeline().get("viaentities_handler"));
	}

	@Test
	void reloadDiscardsMessagesFromPreviousMappingGeneration() throws Exception {
		QuietPlayer player = new QuietPlayer(server);
		server.addPlayer(player);
		player.mockViewDistance();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		AtomicInteger messages = new AtomicInteger();
		PlayerManager playerManager = proxy(PlayerManager.class, (proxy, method, args) -> {
			if (method.getName().equals("sendPacket")) {
				messages.incrementAndGet();
				return null;
			}
			throw new UnsupportedOperationException(method.getName());
		});
		var previousApi = PacketEvents.getAPI();
		PacketEvents.setAPI(new PacketEventsAPI<Plugin>() {
			@Override public boolean isLoaded() { return true; }
			@Override public void init() {}
			@Override public boolean isInitialized() { return true; }
			@Override public boolean isTerminated() { return false; }
			@Override public Plugin getPlugin() { return plugin; }
			@Override public ServerManager getServerManager() { return () -> ServerVersion.V_1_18_2; }
			@Override public ProtocolManager getProtocolManager() { return null; }
			@Override public PlayerManager getPlayerManager() { return playerManager; }
			@Override public NettyManager getNettyManager() { return null; }
			@Override public ChannelInjector getInjector() { return null; }
		});
		server.getScheduler().cancelTasks(plugin);
		try {
			viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
			channel.runPendingTasks();
			viaEntities.sendClientMessage(player, viaEntities.entityMappingManager, new byte[] {1});
			viaEntities.onTuffXReload();
			channel.runPendingTasks();
			assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
			server.getScheduler().performTicks(2);
			assertEquals(1, messages.get());
		} finally {
			server.getScheduler().cancelTasks(plugin);
			PacketEvents.setAPI(previousApi);
		}
	}

	@Test
	void exhaustedRetriesAllowANewHandshake() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		failInstallation.set(true);
		var previousApi = PacketEvents.getAPI();
		PacketEvents.setAPI(SpigotPacketEventsBuilder.buildNoCache(plugin));
		server.getScheduler().cancelTasks(plugin);
		try {
			viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
			channel.runPendingTasks();
			for (int i = 0; i < 2; i++) {
				server.getScheduler().performTicks(20);
				channel.runPendingTasks();
			}
			assertEquals(3, installationAttempts.get());
			assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
			server.getScheduler().performTicks(40);
			channel.runPendingTasks();
			assertEquals(3, installationAttempts.get());

			failInstallation.set(false);
			viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
			channel.runPendingTasks();
			assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
			assertEquals(4, installationAttempts.get());
		} finally {
			server.getScheduler().cancelTasks(plugin);
			PacketEvents.setAPI(previousApi);
		}
	}

	@Test
	void reloadRetriesPreviouslyFailedInstallation() throws Exception {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		failInstallation.set(true);
		viaEntities.onPluginMessageReceived(ViaEntitiesPlugin.SERVERBOUND_CHANNEL, player, handshake());
		channel.runPendingTasks();
		assertFalse(viaEntities.isPlayerEnabled(player.getUniqueId()));
		EntityInjector failedInjector = viaEntities.getEntityInjector();

		failInstallation.set(false);
		viaEntities.onTuffXReload();
		assertNotSame(failedInjector, viaEntities.getEntityInjector());
		channel.runPendingTasks();
		assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
		assertNotNull(channel.pipeline().get("viaentities_handler"));
	}

	private static byte[] handshake() throws IOException {
		byte[] payload = "start".getBytes(StandardCharsets.UTF_8);
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			 DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(0);
			out.writeInt(0);
			out.writeInt(0);
			out.writeByte(payload.length);
			out.write(payload);
			return bytes.toByteArray();
		}
	}

	private static <T> T proxy(Class<T> type, java.lang.reflect.InvocationHandler handler) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
	}

	private static class QuietPlayer extends PlayerMock {
		private World world;

		QuietPlayer(ServerMock server) {
			super(server, "quiet");
		}

		void mockViewDistance() {
			World actual = super.getWorld();
			world = proxy(World.class, (proxy, method, args) -> {
				if (method.getName().equals("getViewDistance")) return 0;
				try {
					return method.invoke(actual, args);
				} catch (InvocationTargetException e) {
					throw e.getCause();
				}
			});
		}

		@Override
		public World getWorld() {
			return world != null ? world : super.getWorld();
		}

		@Override
		public List<Entity> getNearbyEntities(double x, double y, double z) {
			return List.of();
		}
	}
}
