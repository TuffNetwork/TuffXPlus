package tf.tuff.tuffactions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.entity.PlayerMock;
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

	@Test
	void restrictionCompletionsRequireEnabledFeatureAndAllowPermission() {
		Player player = server.addPlayer();
		player.addAttachment(plugin, "tuffx.restrictions.command.allow", false);
		plugin.getConfig().set("restrictions.disallow", List.of("example-module"));
		var command = plugin.getCommand("restrictions");
		var completer = command.getTabCompleter();
		String[] args = {"allow", ""};

		assertTrue(completer.onTabComplete(player, command, "restrictions", args).isEmpty());
		player.addAttachment(plugin, "tuffx.restrictions.command.allow", true);
		assertEquals(List.of("example-module"), completer.onTabComplete(player, command, "restrictions", args));

		plugin.getConfig().set("restrictions.enabled", false);
		plugin.tuffActions.onTuffXReload();
		assertTrue(completer.onTabComplete(player, command, "restrictions", args).isEmpty());
	}

	@Test
	void restrictionCommandPermissionIsOptionalAndStillRequiresSubcommandPermission() {
		PlayerMock player = server.addPlayer();
		var permissions = player.addAttachment(plugin);
		permissions.setPermission("tuffx.restrictions.command", false);
		permissions.setPermission("tuffx.restrictions.command.allow", true);
		permissions.setPermission("tuffx.restrictions.command.disallow", true);
		plugin.getConfig().set("restrictions.disallow", new ArrayList<>(List.of("example-module")));
		var command = plugin.getCommand("restrictions");
		var executor = command.getExecutor();
		var completer = command.getTabCompleter();

		executor.onCommand(player, command, "restrictions", new String[] {"allow", "example-module"});
		assertTrue(plugin.getConfig().getStringList("restrictions.disallow").isEmpty());
		player.nextMessage();

		plugin.getConfig().set("restrictions.disallow", new ArrayList<>(List.of("example-module")));
		plugin.getConfig().set("restrictions.require-command-permission", true);
		executor.onCommand(player, command, "restrictions", new String[] {"allow", "example-module"});
		assertEquals("\u00A7cYou do not have permission to use this command.", player.nextMessage());
		executor.onCommand(player, command, "restrictions", new String[] {"disallow", "another-module"});
		assertEquals("\u00A7cYou do not have permission to use this command.", player.nextMessage());
		assertEquals(List.of("example-module"), plugin.getConfig().getStringList("restrictions.disallow"));
		assertTrue(completer.onTabComplete(player, command, "restrictions", new String[] {""}).isEmpty());
		assertTrue(completer.onTabComplete(player, command, "restrictions", new String[] {"allow", ""}).isEmpty());

		permissions.setPermission("tuffx.restrictions.command", true);
		assertEquals(List.of("example-module"),
			completer.onTabComplete(player, command, "restrictions", new String[] {"allow", ""}));
		permissions.setPermission("tuffx.restrictions.command.disallow", false);
		executor.onCommand(player, command, "restrictions", new String[] {"disallow", "another-module"});
		assertEquals("\u00A7cYou do not have permission to use this command.", player.nextMessage());
		executor.onCommand(player, command, "restrictions", new String[] {"allow", "example-module"});
		assertTrue(plugin.getConfig().getStringList("restrictions.disallow").isEmpty());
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
