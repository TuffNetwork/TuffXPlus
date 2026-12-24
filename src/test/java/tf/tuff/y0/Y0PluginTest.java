package tf.tuff.y0;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.common.cache.Cache;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.entity.PlayerMock;
import tf.tuff.TuffX;

class Y0PluginTest {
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
	void invalidHandshakeDoesNotMarkPlayerReady() {
		Player player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;

		assertDoesNotThrow(() ->
			y0.onPluginMessageReceived(Y0Plugin.CHANNEL, player, new byte[12]));
		assertDoesNotThrow(() ->
			y0.onPluginMessageReceived(Y0Plugin.CHANNEL, player, null));
		assertDoesNotThrow(() ->
			y0.onPluginMessageReceived(Y0Plugin.CHANNEL, null, new byte[0]));
		assertFalse(y0.isPlayerReady(player));
	}

	@Test
	void lifecycleTransitionsReinitializesMappings() {
		Y0Plugin y0 = plugin.y0Plugin;
		assertNotNull(y0.viaIds);

		plugin.getConfig().set("y0.y0-enabled", false);
		assertDoesNotThrow(y0::onTuffXReload);
		assertFalse(y0.isEnabled());
		assertNull(y0.viaIds);

		plugin.getConfig().set("y0.y0-enabled", true);
		assertDoesNotThrow(y0::onTuffXReload);
		assertTrue(y0.isEnabled());
		assertNotNull(y0.viaIds);
	}

	@Test
	void emptyWorldAllowlistDoesNotEnableDefaultWorld() throws Exception {
		Player player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		plugin.getConfig().set("y0.enabled-worlds", List.of());
		y0.onTuffXReload();
		byte[] ready = "ready2".getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(0);
			out.writeInt(0);
			out.writeInt(0);
			out.writeByte(ready.length);
			out.write(ready);
		}
		y0.onPluginMessageReceived(Y0Plugin.CHANNEL, player, bytes.toByteArray());
		assertFalse(y0.isPlayerReady(player));
		readyPlayers(y0).add(player.getUniqueId());
		Y0Plugin.WorldChunk key = new Y0Plugin.WorldChunk(player.getWorld().getName(), 100, 100);
		chunkCache(y0).put(key, new ObjectArrayList<>(List.of(new byte[] {1})));

		assertNull(y0.getY0DataForChunk(player, 100, 100));
		plugin.getConfig().set("y0.enabled-worlds", List.of(player.getWorld().getName()));
		y0.onTuffXReload();
		chunkCache(y0).put(key, new ObjectArrayList<>(List.of(new byte[] {1})));
		assertArrayEquals(new byte[] {1}, y0.getY0DataForChunk(player, 100, 100));
	}

	@Test
	void readySessionResumesAfterLiveDisableAndEnable() throws Exception {
		Player player = server.addPlayer();
		Player unreadyPlayer = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		readyPlayers(y0).add(player.getUniqueId());

		plugin.getConfig().set("y0.y0-enabled", false);
		y0.onTuffXReload();
		assertFalse(y0.isPlayerReady(player));
		plugin.getConfig().set("y0.y0-enabled", true);
		y0.onTuffXReload();
		assertTrue(y0.isPlayerReady(player));
		assertFalse(y0.isPlayerReady(unreadyPlayer));
	}

	@Test
	void staleSessionIsNotRestoredForSameUuid() throws Exception {
		PlayerMock player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		readyPlayers(y0).add(player.getUniqueId());
		plugin.getConfig().set("y0.y0-enabled", false);
		y0.onTuffXReload();

		PlayerMock staleSession = new PlayerMock(server, player.getName(), player.getUniqueId());
		suspendedPlayers(y0).put(player.getUniqueId(), new WeakReference<>(staleSession));
		plugin.getConfig().set("y0.y0-enabled", true);
		y0.onTuffXReload();

		assertFalse(y0.isPlayerReady(player));
	}

	@Test
	void findsMappingFileFallbacks() throws IOException {
		assertMappingVersion("26.1.2", "26.1");
		assertMappingVersion("1.21.11", "1.21.11");
		assertMappingVersion("1.21.10", "1.21.9");
		assertMappingVersion("1.21.1", "1.21");
	}

	private void assertMappingVersion(String serverVersion, String expectedVersion) throws IOException {
		ViaBlockIds.MappingFile mapping = plugin.y0Plugin.viaIds.findMappingFile(serverVersion);
		assertNotNull(mapping.stream());
		try (InputStream ignored = mapping.stream()) {
			assertEquals(expectedVersion, mapping.version());
		}
	}

	@Test
	void sectionPayloadHasCoordsBlockIdAndLight() throws IOException {
		Y0Plugin y0 = plugin.y0Plugin;
		BlockData stone = Material.STONE.createBlockData();
		ChunkSnapshot snapshot = snapshot(stone);

		byte[] payload = y0.createSectionPayload(
			snapshot,
			7,
			-3,
			-1,
			new Object2ObjectOpenHashMap<>());

		assertNotNull(payload);
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
			assertEquals("chunk_data", in.readUTF());
			assertEquals(7, in.readInt());
			assertEquals(-3, in.readInt());
			assertEquals(-1, in.readInt());

			byte[] section = new byte[12288];
			in.readFully(section);
			assertEquals(-1, in.read());

			int index = ((4 << 8) | (3 << 4) | 2) * 3;
			int[] legacy = y0.viaIds.toLegacy(stone);
			short expectedBlock = (short) ((legacy[1] << 12) | (legacy[0] & 0xFFF));
			short actualBlock = (short) (((section[index] & 0xFF) << 8) | (section[index + 1] & 0xFF));

			assertEquals(expectedBlock, actualBlock);
			assertEquals((byte) 0x95, section[index + 2]);
		}
	}

	private static ChunkSnapshot snapshot(BlockData stone) {
		BlockData air = Material.AIR.createBlockData();
		return (ChunkSnapshot) Proxy.newProxyInstance(
				ChunkSnapshot.class.getClassLoader(),
				new Class<?>[] { ChunkSnapshot.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getBlockData" ->
						((int) args[0] == 2 && (int) args[1] == -12 && (int) args[2] == 3) ? stone : air;
					case "getBlockSkyLight" ->
						((int) args[0] == 2 && (int) args[1] == -12 && (int) args[2] == 3) ? 9 : 0;
					case "getBlockEmittedLight" ->
						((int) args[0] == 2 && (int) args[1] == -12 && (int) args[2] == 3) ? 5 : 0;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					case "toString" -> "TestChunkSnapshot";
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	@Test
	void chunkDataLookupRequiresReadyAndCombinesCachedSections() throws Exception {
		Player player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		assertNull(y0.getY0DataForChunk(player, 100, 100));

		readyPlayers(y0).add(player.getUniqueId());
		assertTrue(y0.isPlayerReady(player));

		byte[] firstSection = {1, 2};
		byte[] secondSection = {3, 4, 5};
		Y0Plugin.WorldChunk key = new Y0Plugin.WorldChunk(player.getWorld().getName(), 100, 100);
		chunkCache(y0).put(key, new ObjectArrayList<>(java.util.List.of(firstSection, secondSection)));

		byte[] combined = y0.getY0DataForChunk(player, 100, 100);
		assertArrayEquals(new byte[] {1, 2, 3, 4, 5}, combined);
		assertSame(combined, y0.getY0DataForChunk(player, 100, 100));
	}

	@SuppressWarnings("unchecked")
	private static Cache<Y0Plugin.WorldChunk, ObjectArrayList<byte[]>> chunkCache(Y0Plugin y0)
		throws ReflectiveOperationException {
		Field field = Y0Plugin.class.getDeclaredField("chunkCache");
		field.setAccessible(true);
		return (Cache<Y0Plugin.WorldChunk, ObjectArrayList<byte[]>>) field.get(y0);
	}

	@SuppressWarnings("unchecked")
	private static Set<UUID> readyPlayers(Y0Plugin y0) throws ReflectiveOperationException {
		Field field = Y0Plugin.class.getDeclaredField("readyPlayers");
		field.setAccessible(true);
		return (Set<UUID>) field.get(y0);
	}

	@SuppressWarnings("unchecked")
	private static Map<UUID, WeakReference<Player>> suspendedPlayers(Y0Plugin y0)
		throws ReflectiveOperationException {
		Field field = Y0Plugin.class.getDeclaredField("suspendedPlayers");
		field.setAccessible(true);
		return (Map<UUID, WeakReference<Player>>) field.get(y0);
	}
}
