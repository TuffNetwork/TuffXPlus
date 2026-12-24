package tf.tuff.viaentities;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import tf.tuff.TuffX;

class ViaEntitiesPluginTest {
	private ServerMock server;
	private TuffX plugin;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.load(TuffX.class);
	}

	@AfterEach
	void tearDown() {
		server.getScheduler().cancelTasks(plugin);
		MockBukkit.unmock();
	}

	@Test
	void handshakeTrackingSurvivesReloadAndTemporaryDisable() throws IOException {
		Player player = server.addPlayer();
		ViaEntitiesPlugin viaEntities = plugin.viaEntitiesPlugin;
		UUID playerId = player.getUniqueId();

		assertNotNull(viaEntities.entityMappingManager);
		assertDoesNotThrow(() ->
			viaEntities.onPluginMessageReceived(
				ViaEntitiesPlugin.SERVERBOUND_CHANNEL,
				player,
				handshake()));
		assertTrue(viaEntities.isPlayerEnabled(playerId));

		assertDoesNotThrow(viaEntities::onTuffXReload);
		assertTrue(viaEntities.isPlayerEnabled(playerId));

		plugin.getConfig().set("viaentities.viaentities-enabled", false);
		assertDoesNotThrow(viaEntities::onTuffXReload);
		assertFalse(viaEntities.isEnabled());
		assertNull(viaEntities.entityMappingManager);
		assertFalse(viaEntities.isPlayerEnabled(playerId));

		plugin.getConfig().set("viaentities.viaentities-enabled", true);
		assertDoesNotThrow(viaEntities::onTuffXReload);
		assertTrue(viaEntities.isEnabled());
		assertNotNull(viaEntities.entityMappingManager);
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
			assertTrue(viaEntities.isPlayerEnabled(player.getUniqueId()));
		} finally {
			executor.shutdownNow();
		}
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
}
