package tf.tuff;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

class TuffXTest {

	private static ServerMock server;
	private static TuffX plugin;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		assertNotNull(server, "Mock server should be created");

		plugin = MockBukkit.load(TuffX.class);
		assertNotNull(plugin, "Plugin should be loaded");
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	@Test
	void pluginEnablesSuccessfully() {
		assertTrue(plugin.isEnabled(), "Plugin should be enabled after load");

		assertNotNull(plugin.y0Plugin, "y0Plugin should be initialized after plugin load");
		assertTrue(plugin.y0Plugin.isEnabled(), "y0Plugin should be enabled");
		assertNotNull(plugin.viaBlocksPlugin, "ViaBlocks should be initialized after plugin load");
		assertTrue(plugin.viaBlocksPlugin.isEnabled(), "ViaBlocks should be enabled");
		assertNotNull(plugin.viaEntitiesPlugin, "ViaEntities should be initialized after plugin load");
		assertTrue(plugin.viaEntitiesPlugin.isEnabled(), "ViaEntities should be enabled");
		assertNotNull(plugin.tuffActions, "TuffActions should be initialized after plugin load");
	}

	@Test
	void reloadDoesNotThrow() {
		assertDoesNotThrow(() -> plugin.reloadTuffX(),
			"reloadTuffX() should not throw");
	}

}
