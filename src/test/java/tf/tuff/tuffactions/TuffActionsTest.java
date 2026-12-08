package tf.tuff.tuffactions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import tf.tuff.TuffX;

class TuffActionsTest {
	private ServerMock server;
	private TuffX plugin;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.load(TuffX.class);
		TuffActions.tuffPlayers.clear();
	}

	@AfterEach
	void tearDown() {
		TuffActions.tuffPlayers.clear();
		server.getScheduler().cancelTasks(plugin);
		MockBukkit.unmock();
	}

	@Test
	void invalidMessageDoNotMarkTuff() throws IOException {
		Player player = server.addPlayer();

		plugin.tuffActions.onPluginMessageReceived(
			TuffActions.CHANNEL,
			player,
			message("swimming_state", new byte[0]));
		assertFalse(TuffActions.tuffPlayers.contains(player.getUniqueId()));

		byte[] truncatedCreativePayload = new byte[] {3, 'S', 'T', 'O'};
		plugin.tuffActions.onPluginMessageReceived(
			TuffActions.CHANNEL,
			player,
			message("give_creative_item", truncatedCreativePayload));
		assertFalse(TuffActions.tuffPlayers.contains(player.getUniqueId()));
	}

	@Test
	void trackingAddsAndClearsCorrectly() throws IOException {
		Player player = server.addPlayer();
		plugin.tuffActions.onPluginMessageReceived(
			TuffActions.CHANNEL,
			player,
			message("swim_ready", new byte[0]));
		assertTrue(TuffActions.tuffPlayers.contains(player.getUniqueId()));

		UUID anotherPlayer = UUID.randomUUID();
		TuffActions.tuffPlayers.add(anotherPlayer);
		plugin.tuffActions.onTuffXDisable();

		assertTrue(TuffActions.tuffPlayers.isEmpty());
		assertFalse(plugin.tuffActions.getRestrictions().isEnabled());
	}

	private static byte[] message(String action, byte[] payload) throws IOException {
		byte[] actionBytes = action.getBytes(StandardCharsets.UTF_8);
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			 DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(0);
			out.writeInt(0);
			out.writeInt(0);
			out.writeByte(actionBytes.length);
			out.write(actionBytes);
			out.write(payload);
			return bytes.toByteArray();
		}
	}
}
