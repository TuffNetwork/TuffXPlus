package tf.tuff.viablocks;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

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
import tf.tuff.TuffX;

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

	private static boolean isListenerRegistered(HandlerList handlers, Object listener) {
		for (RegisteredListener registeredListener : handlers.getRegisteredListeners()) {
			if (registeredListener.getListener() == listener) return true;
		}
		return false;
	}
}
