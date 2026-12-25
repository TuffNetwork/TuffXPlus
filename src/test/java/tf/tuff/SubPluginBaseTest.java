package tf.tuff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.event.EventHandler;
import org.bukkit.plugin.messaging.Messenger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import tf.tuff.base.SubPluginBase;

class SubPluginBaseTest {
	private static final String CHANNEL = "test:subplugin_lifecycle";

	private ServerMock server;
	private TuffX plugin;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.load(TuffX.class);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	@Test
	void lifecycleTransitionsMaintainResources() {
		ProbeSubPlugin subPlugin = new ProbeSubPlugin(plugin, true);

		subPlugin.onTuffXEnable();

		assertEquals(List.of("startup", "enable"), subPlugin.lifecycle);
		assertChannelsRegistered(true);
		fireProbeEvent();
		assertEquals(1, subPlugin.eventCount);

		subPlugin.onTuffXReload();

		assertEquals(List.of("startup", "enable", "shutdown", "startup"), subPlugin.lifecycle);
		assertChannelsRegistered(true);
		fireProbeEvent();
		assertEquals(2, subPlugin.eventCount);

		subPlugin.configuredEnabled = false;
		subPlugin.onTuffXReload();

		assertEquals(List.of("startup", "enable", "shutdown", "startup", "disable", "shutdown"), subPlugin.lifecycle);
		assertChannelsRegistered(false);
		fireProbeEvent();
		assertEquals(2, subPlugin.eventCount);

		subPlugin.configuredEnabled = true;
		subPlugin.onTuffXReload();

		assertEquals(List.of("startup", "enable", "shutdown", "startup", "disable", "shutdown", "startup", "enable"),
			subPlugin.lifecycle);
		assertChannelsRegistered(true);
		fireProbeEvent();
		assertEquals(3, subPlugin.eventCount);

		subPlugin.onTuffXDisable();

		assertChannelsRegistered(false);
		fireProbeEvent();
		assertEquals(3, subPlugin.eventCount);
	}

	@Test
	void subPluginsStartOnlyAfterEnablingOnReload() {
		ProbeSubPlugin subPlugin = new ProbeSubPlugin(plugin, false);

		subPlugin.onTuffXEnable();

		assertTrue(subPlugin.lifecycle.isEmpty());
		assertChannelsRegistered(false);
		fireProbeEvent();
		assertEquals(0, subPlugin.eventCount);

		subPlugin.configuredEnabled = true;
		subPlugin.onTuffXReload();

		assertEquals(List.of("startup", "enable"), subPlugin.lifecycle);
		assertChannelsRegistered(true);
		fireProbeEvent();
		assertEquals(1, subPlugin.eventCount);

		subPlugin.onTuffXDisable();

		assertChannelsRegistered(false);
	}

	@Test
	void failedStartupIsCleanedUpAndRetriedOnReload() {
		ProbeSubPlugin subPlugin = new ProbeSubPlugin(plugin, true);
		subPlugin.failStartup = true;

		assertThrows(IllegalStateException.class, subPlugin::onTuffXEnable);

		assertEquals(List.of("startup", "shutdown"), subPlugin.lifecycle);
		assertChannelsRegistered(false);

		subPlugin.failStartup = false;
		subPlugin.onTuffXReload();

		assertEquals(List.of("startup", "shutdown", "startup", "enable"), subPlugin.lifecycle);
		assertChannelsRegistered(true);
	}

	private void assertChannelsRegistered(boolean registered) {
		Messenger messenger = server.getMessenger();
		assertEquals(registered, messenger.isOutgoingChannelRegistered(plugin, CHANNEL));
		assertEquals(registered, messenger.isIncomingChannelRegistered(plugin, CHANNEL));
	}

	private void fireProbeEvent() {
		server.getPluginManager().callEvent(new ProbeEvent());
	}

	private static final class ProbeSubPlugin extends SubPluginBase {
		private final List<String> lifecycle = new ArrayList<>();
		private boolean configuredEnabled;
		private boolean failStartup;
		private int eventCount;

		private ProbeSubPlugin(TuffX plugin, boolean configuredEnabled) {
			super(plugin, "Probe");
			this.configuredEnabled = configuredEnabled;
			setListener(null);
			setChannel(CHANNEL);
		}

		@Override
		protected void loadConfig() {
			setEnabled(configuredEnabled);
		}

		@Override
		protected void startup() {
			lifecycle.add("startup");
			if (failStartup) throw new IllegalStateException("startup failed");
		}

		@Override
		protected void onEnable() {
			lifecycle.add("enable");
		}

		@Override
		protected void onDisable() {
			lifecycle.add("disable");
		}

		@Override
		protected void shutdown() {
			lifecycle.add("shutdown");
		}

		@Override
		public void onPluginMessageReceived(String channel, Player player, byte[] message) {}

		@EventHandler
		public void onProbe(ProbeEvent event) {
			eventCount++;
		}
	}

	private static final class ProbeEvent extends Event {
		private static final HandlerList HANDLERS = new HandlerList();

		@Override
		public HandlerList getHandlers() {
			return HANDLERS;
		}

		@SuppressWarnings("unused")
		public static HandlerList getHandlerList() {
			return HANDLERS;
		}
	}
}
