package tf.tuff.netty;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public abstract class BaseInjector {

	private final String handlerName;

	protected BaseInjector(String handlerName) {
		this.handlerName = handlerName;
	}

	protected abstract ChannelHandler createHandler(Player player);

	protected void onPostInject(Player player) {
	}

	public void inject(Player player) {
		injectAsync(player).whenComplete((ignored, error) -> {
			if (error != null) {
				player.getServer().getLogger().log(Level.WARNING, "Cannot inject packet handler for " + player.getName(), error);
				return;
			}
			try {
				onPostInject(player);
			} catch (RuntimeException e) {
				player.getServer().getLogger().log(Level.WARNING, "Post-injection setup failed for " + player.getName(), e);
			}
		});
	}

	public CompletableFuture<Void> injectAsync(Player player) {
		CompletableFuture<Void> result = new CompletableFuture<>();
		try {
			UserConnection viaConnection = getViaConnection(player, "inject");
			if (viaConnection == null) throw new IllegalStateException("ViaVersion connection is unavailable");
			Channel channel = viaConnection.getChannel();
			if (channel == null) throw new IllegalStateException("Player channel is unavailable");
			channel.eventLoop().execute(() -> {
				try {
					if (!channel.isOpen()) throw new IllegalStateException("Player channel is closed");
					if (channel.pipeline().get(handlerName) != null)
						channel.pipeline().remove(handlerName);

					String targetHandler = null;
					String[] anchors = {"packet_handler", "encoder", "via-encoder"};
					for (int i = 0; i < anchors.length; ++i) {
						if (channel.pipeline().get(anchors[i]) != null) {
							targetHandler = anchors[i];
							break;
						}
					}

					ChannelHandler handler = createHandler(player);
					if (targetHandler != null)
						channel.pipeline().addBefore(targetHandler, handlerName, handler);
					else channel.pipeline().addFirst(handlerName, handler);

					if (channel.pipeline().get(handlerName) != handler)
						throw new IllegalStateException("Packet handler was not installed");
					result.complete(null);
				} catch (Exception e) {
					result.completeExceptionally(e);
				}
			});
		} catch (RuntimeException e) {
			result.completeExceptionally(e);
		}
		return result;
	}

	public void eject(Player player) {
		UserConnection viaConnection = getViaConnection(player, "eject");
		if (viaConnection == null) return;

		Channel channel = viaConnection.getChannel();
		if (channel != null && channel.isOpen()) {
			channel.eventLoop().submit(() -> {
				try {
					if (channel.pipeline().get(handlerName) != null)
						channel.pipeline().remove(handlerName);
				} catch (Exception e) {}
			});
		}
	}

	private UserConnection getViaConnection(Player player, String operation) {
		try {
			var api = Via.getAPI();
			if (api == null) {
				player.getServer().getLogger().warning("Cannot " + operation + " packet handler for " + player.getName() + ": ViaVersion API is unavailable.");
				return null;
			}
			return api.getConnection(player.getUniqueId());
		} catch (IllegalArgumentException e) {
			player.getServer().getLogger().log(Level.WARNING, "Cannot " + operation + " packet handler for " + player.getName() + ": ViaVersion API is unavailable.", e);
			return null;
		}
	}
}
