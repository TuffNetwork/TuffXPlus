package tf.tuff.tuffactions;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.EntityToggleSwimEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import tf.tuff.TuffX;
import tf.tuff.base.SubPluginBase;
import tf.tuff.tuffactions.creative.CreativeMenu;
import tf.tuff.tuffactions.restrictions.Restrictions;
import tf.tuff.tuffactions.swimming.Swimming;
import tf.tuff.util.SchedulerCompat;

public class TuffActions extends SubPluginBase {

	public static final String CHANNEL = "eagler:tuffactions";

	private Swimming swimmingManager;
	private CreativeMenu creativeManager;
	private Restrictions restrictions;
	
	public static final Set<UUID> tuffPlayers = ConcurrentHashMap.newKeySet();

	public TuffActions(TuffX plugin){
		super(plugin, "TuffActions");
		setListener(this);
		setChannel(CHANNEL);
	}

	@Override
	protected void loadConfig() {
		setEnabled(true);
		info("TuffActions has been enabled");
		info("Enabling features...");

		swimmingManager.onConfigLoad();
		creativeManager.onConfigLoad();
		restrictions.onConfigLoad();
	}

	@Override
	public void onTuffXEnable() {
		this.swimmingManager = new Swimming(this);
		this.creativeManager = new CreativeMenu(this);
		this.restrictions = new Restrictions(this);

		super.onTuffXEnable();
	}

	@Override
	protected void onDisable() {
		if (swimmingManager != null) swimmingManager.onPluginDisable();
		if (creativeManager != null) creativeManager.onPluginDisable();
		if (restrictions != null) restrictions.onPluginDisable();
		tuffPlayers.clear();
	}

	public Restrictions getRestrictions() {
		return restrictions;
	}

	@Override
	public void onPluginMessageReceived(String channel, Player player, byte[] message) {
		if (player == null || !player.isOnline() || !CHANNEL.equals(channel)) return;
		if (message == null || message.length < 13) return;
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
			in.readInt();
			in.readInt();
			in.readInt();
			int actionLength = in.readUnsignedByte();
			if (actionLength == 0 || in.available() < actionLength) return;
			byte[] actionBytes = new byte[actionLength];
			in.readFully(actionBytes);
			String action = new String(actionBytes, StandardCharsets.UTF_8);

			// Validate action payloads

			boolean state = false;
			String item = null;
			String blockName = null;
			int amount = 0;
			int hotbarSlot = 0;

			if ("swimming_state".equals(action) || "elytra_state".equals(action)) {
				if (in.available() < 1) return;
				state = in.readBoolean();
			} else if ("give_creative_item".equals(action)) {
				if (in.available() < 1) return;
				int itemLength = in.readUnsignedByte();
				if (in.available() < itemLength + Integer.BYTES) return;
				byte[] itemBytes = new byte[itemLength];
				in.readFully(itemBytes);
				item = new String(itemBytes, StandardCharsets.UTF_8);
				amount = in.readInt();
			} else if ("pick_viablock".equals(action)) {
				if (in.available() < 1) return;
				int blockLength = in.readUnsignedByte();
				if (in.available() < blockLength + 1) return;
				byte[] blockBytes = new byte[blockLength];
				in.readFully(blockBytes);
				blockName = new String(blockBytes, StandardCharsets.UTF_8);
				hotbarSlot = in.readUnsignedByte();
			}

			// Only if payload is valid: mark as Tuff and continue

			tuffPlayers.add(player.getUniqueId());

			if ("swimming_state".equals(action)) {
				swimmingManager.handleSwimState(player, state);
			} else if ("elytra_state".equals(action)) {
				swimmingManager.handleElytraState(player, state);
			} else if ("swim_ready".equals(action)){
				swimmingManager.handleSwimReady(player);
			} else if ("creative_ready".equals(action)){
				creativeManager.handleCreativeReady(player);
			} else if ("give_creative_item".equals(action)){
				if (!creativeManager.isEnabled()) return;
				if (player.getGameMode() != GameMode.CREATIVE) return;
				creativeManager.handlePlaceholderTaken(player, item, amount);
			} else if ("pick_viablock".equals(action)){
				if (!creativeManager.isEnabled()) return;
				if (player.getGameMode() != GameMode.CREATIVE) return;
				creativeManager.handlePickViablock(player, blockName, hotbarSlot);
			} else if ("restrictions_ready".equals(action)) {
				restrictions.handleRestrictionsReady(player);
			}
		} catch (IOException e) {
			log(Level.WARNING, "Failed to read a plugin message from " + player.getName(), e);
		}
	}

	public void sendPluginMessage(Player player, byte[] payload) {
		sendPluginMessage(player, CHANNEL, payload);
	}

	public void sendPluginMessage(Player player, String channel, byte[] payload) {
		SchedulerCompat.sendPluginMessage(plugin, player, channel, payload);
	}

	@EventHandler
	public void onPlayerQuit(PlayerQuitEvent event) {
		swimmingManager.handlePlayerQuit(event);
		tuffPlayers.remove(event.getPlayer().getUniqueId());
	}

	@EventHandler
	public void onToggleSwim(EntityToggleSwimEvent event) {
		swimmingManager.handleToggleSwim(event);
	}

	@EventHandler
	public void onPlayerInventoryClick(InventoryClickEvent event) {
		creativeManager.onPlayerInventoryClick(event);
	}

}
