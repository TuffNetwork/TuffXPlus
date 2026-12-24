package tf.tuff.viablocks;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.messaging.Messenger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.entity.PlayerMock;
import tf.tuff.TuffX;
import tf.tuff.netty.ChunkInjector;

class ViaBlocksPluginTest {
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
	void disablingDoesNotReplayJoinWorkForPreviouslyEnabledOnlinePlayers() {
		Player player = server.addPlayer();
		ViaBlocksPlugin viaBlocks = plugin.viaBlocksPlugin;
		UUID playerId = player.getUniqueId();

		assertFalse(viaBlocks.hasPlayerJoinedBefore(player));
		assertTrue(isListenerRegistered(BlockPlaceEvent.getHandlerList(), viaBlocks.getBlockListener()));
		viaBlocks.viaBlocksEnabledPlayers.add(playerId);

		plugin.getConfig().set("viablocks.viablocks-enabled", false);
		assertDoesNotThrow(viaBlocks::onTuffXReload);

		assertFalse(viaBlocks.isEnabled());
		assertFalse(viaBlocks.viaBlocksEnabledPlayers.contains(playerId));
		assertFalse(viaBlocks.hasPlayerJoinedBefore(player));
		assertFalse(isListenerRegistered(BlockPlaceEvent.getHandlerList(), viaBlocks.getBlockListener()));
	}

	@Test
	void enabledReloadRestartsWorkersWithoutUnregisteringListenerOrChannels() {
		ViaBlocksPlugin viaBlocks = plugin.viaBlocksPlugin;
		var previousExecutor = viaBlocks.chunkExecutor;

		assertDoesNotThrow(viaBlocks::onTuffXReload);

		assertTrue(viaBlocks.isEnabled());
		assertTrue(previousExecutor.isShutdown());
		assertNotSame(previousExecutor, viaBlocks.chunkExecutor);
		assertTrue(isListenerRegistered(BlockPlaceEvent.getHandlerList(), viaBlocks.getBlockListener()));

		Messenger messenger = server.getMessenger();
		assertTrue(messenger.isOutgoingChannelRegistered(plugin, ViaBlocksPlugin.CLIENTBOUND_CHANNEL));
		assertTrue(messenger.isIncomingChannelRegistered(plugin, ViaBlocksPlugin.SERVERBOUND_CHANNEL));
	}

	@Test
	void handshakeWaitsForReloadTransition() throws Exception {
		PlayerMock player = new HandshakePlayer(server);
		server.addPlayer(player);
		ViaBlocksPlugin viaBlocks = plugin.viaBlocksPlugin;
		AtomicInteger injections = new AtomicInteger();
		viaBlocks.getBlockListener().setChunkInjector(new ChunkInjector(viaBlocks.getBlockListener(), plugin.y0Plugin) {
			@Override
			public void inject(Player ignored) {
				injections.incrementAndGet();
			}
		});
		var executor = Executors.newSingleThreadExecutor();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch completed = new CountDownLatch(1);
		try {
			Future<?> future;
			synchronized (viaBlocks) {
				future = executor.submit(() -> {
					started.countDown();
					try {
						viaBlocks.onPluginMessageReceived(ViaBlocksPlugin.SERVERBOUND_CHANNEL, player, new byte[0]);
					} finally {
						completed.countDown();
					}
				});
				assertTrue(started.await(5, TimeUnit.SECONDS));
				assertFalse(completed.await(200, TimeUnit.MILLISECONDS));
				viaBlocks.onTuffXReload();
			}
			assertTrue(completed.await(5, TimeUnit.SECONDS));
			future.get(5, TimeUnit.SECONDS);
			assertTrue(viaBlocks.isPlayerEnabled(player));
			assertEquals(1, injections.get());

			viaBlocks.onTuffXReload();
			assertTrue(viaBlocks.isPlayerEnabled(player));
			assertEquals(2, injections.get());
			plugin.getConfig().set("viablocks.viablocks-enabled", false);
			viaBlocks.onTuffXReload();
			viaBlocks.onPluginMessageReceived(ViaBlocksPlugin.SERVERBOUND_CHANNEL, player, new byte[0]);
			assertFalse(viaBlocks.isPlayerEnabled(player));
			assertEquals(2, injections.get());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void commandPermissionCanBeRequiredOrDisabled() {
		PlayerMock player = server.addPlayer();
		player.addAttachment(plugin, "tuffx.viablocks.command", false);
		player.addAttachment(plugin, "tuffx.viablocks.command.get", true);
		var command = plugin.getCommand("viablocks");
		var executor = command.getExecutor();
		var completer = command.getTabCompleter();

		executor.onCommand(player, command, "viablocks", new String[] {"get"});
		assertEquals("\u00A7cYou do not have permission to use this command.", player.nextMessage());
		assertTrue(completer.onTabComplete(player, command, "viablocks", new String[] {""}).isEmpty());

		player.addAttachment(plugin, "tuffx.viablocks.command", true);
		assertEquals(List.of("get"), completer.onTabComplete(player, command, "viablocks", new String[] {""}));
		player.addAttachment(plugin, "tuffx.viablocks.command", false);
		plugin.getConfig().set("viablocks.require-command-permission", false);
		assertEquals(List.of("get"), completer.onTabComplete(player, command, "viablocks", new String[] {""}));
		executor.onCommand(player, command, "viablocks", new String[0]);
		assertEquals("\u00A7cInvalid usage. Use: /viablocks <get|refresh>", player.nextMessage());
	}

	private static boolean isListenerRegistered(HandlerList handlers, Object listener) {
		for (RegisteredListener registeredListener : handlers.getRegisteredListeners()) {
			if (registeredListener.getListener() == listener) return true;
		}
		return false;
	}

	public static class HandshakePlayer extends PlayerMock {
		public HandshakePlayer(ServerMock server) {
			super(server, "handshake");
		}

		@Override
		public int getClientViewDistance() {
			return 0;
		}
	}
}
