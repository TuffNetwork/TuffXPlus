package tf.tuff.y0;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.common.cache.Cache;
import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import io.github.retrooper.packetevents.util.folia.FoliaScheduler;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.entity.PlayerMock;
import tf.tuff.TuffX;
import tf.tuff.netty.ChunkInjector;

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
		y0.onPluginMessageReceived(Y0Plugin.CHANNEL, player, readyHandshake());
		assertFalse(y0.isPlayerReady(player));
		readyPlayers(y0).add(player.getUniqueId());
		Y0Plugin.WorldChunk key = new Y0Plugin.WorldChunk(player.getWorld().getName(), 100, 100);
		chunkCache(y0).put(key, new ObjectArrayList<>(List.of(new byte[] {1})));

		assertNull(y0.getY0DataForChunk(player, 100, 100));
		plugin.getConfig().set("y0.enabled-worlds", List.of(player.getWorld().getName()));
		y0.onTuffXReload();
		initializeMappings(y0.viaIds, validMappings());
		chunkCache(y0).put(key, new ObjectArrayList<>(List.of(new byte[] {1})));
		assertArrayEquals(new byte[] {1}, y0.getY0DataForChunk(player, 100, 100));
	}

	@Test
	void readySessionResumesAfterLiveDisableAndEnable() throws Exception {
		Field scheduler = FoliaScheduler.class.getDeclaredField("entityScheduler");
		scheduler.setAccessible(true);
		Object previousScheduler = scheduler.get(null);
		scheduler.set(null, null);
		try {
			PlayerMock player = new ReadyPlayer(server);
			server.addPlayer(player);
			Player unreadyPlayer = server.addPlayer();
			Y0Plugin y0 = plugin.y0Plugin;
			initializeMappings(y0.viaIds, validMappings());
			AtomicInteger injections = new AtomicInteger();
			y0.setChunkInjector(new ChunkInjector(plugin.viaBlocksPlugin.getBlockListener(), y0) {
				@Override
				public void inject(Player ignored) {
					injections.incrementAndGet();
				}
			});
			readyPlayers(y0).add(player.getUniqueId());
			ViaBlockIds oldMappings = y0.viaIds;

			plugin.getConfig().set("y0.y0-enabled", false);
			y0.onTuffXReload();
			assertFalse(y0.isPlayerReady(player));
			plugin.getConfig().set("y0.y0-enabled", true);
			y0.onTuffXReload();
			assertFalse(y0.isPlayerReady(player));
			assertTrue(suspendedPlayers(y0).containsKey(player.getUniqueId()));
			y0.onMappingsReady(oldMappings);
			assertFalse(y0.isPlayerReady(player));
			initializeMappings(y0.viaIds, validMappings());
			assertFalse(y0.isPlayerReady(player));
			var previousApi = PacketEvents.getAPI();
			PacketEvents.setAPI(SpigotPacketEventsBuilder.buildNoCache(plugin));
			try {
				server.getScheduler().performTicks(3);
				assertTrue(y0.isPlayerReady(player));
				assertEquals(1, injections.get());
				y0.onPluginMessageReceived(Y0Plugin.CHANNEL, player, readyHandshake());
				assertEquals(2, injections.get());
			} finally {
				server.getScheduler().cancelTasks(plugin);
				PacketEvents.setAPI(previousApi);
			}
			assertFalse(y0.isPlayerReady(unreadyPlayer));
		} finally {
			server.getScheduler().cancelTasks(plugin);
			scheduler.set(null, previousScheduler);
		}
	}

	@Test
	void staleSessionIsNotRestoredForSameUuid() throws Exception {
		PlayerMock player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		initializeMappings(y0.viaIds, validMappings());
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
	void sectionPayloadHasCoordsBlockIdAndLight() throws Exception {
		Y0Plugin y0 = plugin.y0Plugin;
		initializeMappings(y0.viaIds, validMappings());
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
		initializeMappings(y0.viaIds, validMappings());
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

	@Test
	void handshakeAndChunkEncodingWaitForMappings() throws Exception {
		Player player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		y0.onPluginMessageReceived(Y0Plugin.CHANNEL, player, readyHandshake());
		assertFalse(y0.isPlayerReady(player));
		assertTrue(suspendedPlayers(y0).containsKey(player.getUniqueId()));
		assertThrows(IllegalStateException.class, () -> y0.createSectionPayload(
			snapshot(Material.STONE.createBlockData()), 0, 0, -1, new Object2ObjectOpenHashMap<>()));

		Y0Plugin.WorldChunk key = new Y0Plugin.WorldChunk(player.getWorld().getName(), 0, 0);
		chunkCache(y0).put(key, new ObjectArrayList<>(List.of(new byte[] {1})));
		initializeMappings(y0.viaIds, validMappings());
		assertNull(chunkCache(y0).getIfPresent(key));
		assertFalse(y0.isPlayerReady(player));
		assertArrayEquals(new int[] {5, 2}, y0.viaIds.toLegacy("stone"));
		chunkCache(y0).put(key, new ObjectArrayList<>(List.of(new byte[] {2})));
		y0.onMappingsReady(y0.viaIds);
		assertNotNull(chunkCache(y0).getIfPresent(key));
	}

	@Test
	void failedMappingsDoNotActivatePendingPlayers() throws Exception {
		Player player = server.addPlayer();
		Y0Plugin y0 = plugin.y0Plugin;
		suspendedPlayers(y0).put(player.getUniqueId(), new WeakReference<>(player));
		initializeMappings(y0.viaIds, "not json");
		assertFalse(y0.viaIds.isReady());
		assertFalse(y0.isPlayerReady(player));
		assertTrue(suspendedPlayers(y0).containsKey(player.getUniqueId()));
		initializeMappings(y0.viaIds, "{\"blockstates\":{}}");
		assertFalse(y0.viaIds.isReady());
		assertFalse(y0.isPlayerReady(player));
		ViaBlockIds failedMappings = y0.viaIds;
		y0.onTuffXReload();
		assertFalse(failedMappings == y0.viaIds);
		initializeMappings(y0.viaIds, validMappings());
		assertTrue(y0.viaIds.isReady());
		assertTrue(suspendedPlayers(y0).containsKey(player.getUniqueId()));
	}

	@Test
	void invalidMappingEntriesFailAndCanBeRetried() throws Exception {
		Y0Plugin y0 = plugin.y0Plugin;
		for (String contents : List.of(
				"null",
				"{\"blockstates\":{\"stone\":[null,0]}}",
				"{\"blockstates\":{\"stone\":[1,null]}}",
				"{\"blockstates\":{\"stone\":[\"1\",0]}}",
				"{\"blockstates\":{\"stone\":[1.5,0]}}",
				"{\"blockstates\":{\"stone\":[0,1.0]}}",
				"{\"blockstates\":{\"stone\":[2147483648,0]}}",
				"{\"blockstates\":{\"stone\":[0,-2147483649]}}",
				"{\"blockstates\":{\"stone\":[999999999999999999999,0]}}",
				"{\"blockstates\":{\"stone\":[1]}}",
				"{\"blockstates\":{\"stone\":[1,0],\"chest\":[null,0]}}")) {
			ViaBlockIds invalid = new ViaBlockIds(plugin);
			y0.viaIds = invalid;
			initializeMappings(invalid, contents);
			assertTrue(invalid.hasFailed(), contents);
			assertFalse(invalid.isReady(), contents);

			y0.onTuffXReload();
			assertFalse(invalid == y0.viaIds);
			initializeMappings(y0.viaIds, validMappings());
			assertTrue(y0.viaIds.isReady(), contents);
			assertArrayEquals(new int[] {5, 2}, y0.viaIds.toLegacy("stone"));
		}
	}

	@Test
	void acceptsIntegerMappingBoundaries() throws Exception {
		Y0Plugin y0 = plugin.y0Plugin;
		initializeMappings(y0.viaIds, "{\"blockstates\":{\"stone\":[-2147483648,2147483647]}}");
		assertTrue(y0.viaIds.isReady());
		assertArrayEquals(new int[] {Integer.MIN_VALUE, Integer.MAX_VALUE}, y0.viaIds.toLegacy("stone"));
	}

	@Test
	void reloadDrainsAcceptedChunkRequestsWithActiveMappings() throws Exception {
		Y0Plugin y0 = plugin.y0Plugin;
		initializeMappings(y0.viaIds, validMappings());
		Player realPlayer = server.addPlayer();
		readyPlayers(y0).add(realPlayer.getUniqueId());

		CountDownLatch processing = new CountDownLatch(1);
		CountDownLatch resume = new CountDownLatch(1);
		CountDownLatch draining = new CountDownLatch(1);
		CountDownLatch completed = new CountDownLatch(1);
		AtomicBoolean firstBlock = new AtomicBoolean(true);
		AtomicReference<byte[]> result = new AtomicReference<>();
		ChunkSnapshot delegate = snapshot(Material.STONE.createBlockData());
		ChunkSnapshot snapshot = (ChunkSnapshot) Proxy.newProxyInstance(
			ChunkSnapshot.class.getClassLoader(), new Class<?>[] {ChunkSnapshot.class},
			(proxy, method, args) -> {
				if (method.getName().equals("getBlockData") && firstBlock.compareAndSet(true, false)) {
					processing.countDown();
					if (!resume.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for reload");
				}
				return method.invoke(delegate, args);
			});
		Chunk chunk = (Chunk) Proxy.newProxyInstance(Chunk.class.getClassLoader(), new Class<?>[] {Chunk.class},
			(proxy, method, args) -> {
				if (method.getName().equals("getChunkSnapshot")) return snapshot;
				throw new UnsupportedOperationException(method.getName());
			});
		World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[] {World.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "getName" -> realPlayer.getWorld().getName();
				case "isChunkLoaded" -> true;
				case "getChunkAt" -> chunk;
				default -> throw new UnsupportedOperationException(method.getName());
			});
		Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[] {Player.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "getUniqueId" -> realPlayer.getUniqueId();
				case "getWorld" -> world;
				case "getName" -> realPlayer.getName();
				default -> throw new UnsupportedOperationException(method.getName());
			});

		Field processorField = Y0Plugin.class.getDeclaredField("chunkProcessor");
		processorField.setAccessible(true);
		ExecutorService original = (ExecutorService) processorField.get(y0);
		original.shutdown();
		assertTrue(original.awaitTermination(5, TimeUnit.SECONDS));
		ThreadPoolExecutor processor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()) {
			@Override
			public void shutdown() {
				super.shutdown();
				draining.countDown();
			}
		};
		processorField.set(y0, processor);
		ExecutorService reloadThread = Executors.newSingleThreadExecutor();
		try {
			y0.cacheChunkWithCallback(player, 0, 0, data -> {
				result.set(data);
				completed.countDown();
			});
			assertTrue(processing.await(5, TimeUnit.SECONDS));
			var reload = reloadThread.submit(y0::onTuffXReload);
			assertTrue(draining.await(5, TimeUnit.SECONDS));
			resume.countDown();
			assertTrue(completed.await(5, TimeUnit.SECONDS));
			assertNotNull(result.get());
			reload.get(5, TimeUnit.SECONDS);
			assertTrue(y0.isPlayerReady(player));
		} finally {
			resume.countDown();
			reloadThread.shutdownNow();
			processor.shutdownNow();
		}
	}

	private void initializeMappings(ViaBlockIds mappings, String contents) throws Exception {
		server.getScheduler().cancelTasks(plugin);
		Field field = ViaBlockIds.class.getDeclaredField("mappingsFile");
		field.setAccessible(true);
		File file = (File) field.get(mappings);
		Files.writeString(file.toPath(), contents);
		Method method = ViaBlockIds.class.getDeclaredMethod("initializeMappings");
		method.setAccessible(true);
		method.invoke(mappings);
	}

	private static String validMappings() {
		return "{\"blockstates\":{\"stone\":[5,2],\"air\":[0,0]}}";
	}

	private static byte[] readyHandshake() throws IOException {
		byte[] ready = "ready2".getBytes(StandardCharsets.UTF_8);
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			 DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(0);
			out.writeInt(0);
			out.writeInt(0);
			out.writeByte(ready.length);
			out.write(ready);
			return bytes.toByteArray();
		}
	}

	public static class ReadyPlayer extends PlayerMock {
		public ReadyPlayer(ServerMock server) {
			super(server, "ready");
		}

		@Override
		public int getClientViewDistance() {
			return 0;
		}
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
