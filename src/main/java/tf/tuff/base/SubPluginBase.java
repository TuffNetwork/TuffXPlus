package tf.tuff.base;

import java.util.logging.Level;

import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.messaging.PluginMessageListener;

import tf.tuff.TuffX;

public abstract class SubPluginBase implements Listener, PluginMessageListener {

    /** The owning Bukkit plugin. */
    public final TuffX plugin;
    /** Name used to identify this sub-plugin in log messages. */
    protected final String name;
    private volatile boolean enabled;
    private boolean activationComplete;
    private boolean debug;

    private boolean listenerEnabled = false;
    private Listener listener = null;

    private String clientBoundChannel = null;
    private String serverBoundChannel = null;

    /**
     * Creates a sub-plugin lifecycle wrapper.
     *
     * @param plugin the owning Bukkit plugin
     * @param name the sub-plugin name used in log messages
     */
    public SubPluginBase(TuffX plugin, String name) {
        this.plugin = plugin;
        this.name = name;
    }

    /**
     * Selects the Bukkit event listener to register when this sub-plugin is enabled.
     * Pass {@code null} to register this sub-plugin instance. Call during setup, before
     * {@link #onTuffXEnable()}.
     *
     * @param listener the listener to register, or {@code null} to register this instance
     */
    protected void setListener(Listener listener) {
        this.listener = listener;
        listenerEnabled = true;
    }

    /**
     * Sets the channel this sub-plugin may send messages on. It is registered during
     * {@link #enable()} and unregistered during disable.
     *
     * @param channel the outgoing plugin-message channel
     */
    protected void setClientBoundChannel(String channel) {
        clientBoundChannel = channel;
    }

    /**
     * Sets the channel this sub-plugin receives messages on. Messages are delivered to
     * this instance's {@link #onPluginMessageReceived(String, org.bukkit.entity.Player, byte[])}
     * method.
     *
     * @param channel the incoming plugin-message channel
     */
    protected void setServerBoundChannel(String channel) {
        serverBoundChannel = channel;
    }

    /**
     * Sets the same channel for outgoing and incoming plugin messages.
     *
     * @param channel the channel to register in both directions
     */
    protected void setChannel(String channel) {
        clientBoundChannel = channel;
        serverBoundChannel = channel;
    }

    /** Returns the enabled state most recently loaded from configuration. */
    public boolean isEnabled() { return enabled; }

    /**
     * Updates the enabled state used to decide whether this sub-plugin starts,
     * reloads, or stops.
     *
     * @param newEnabled whether the sub-plugin should be enabled
     */
    protected void setEnabled(boolean newEnabled) { enabled = newEnabled; }

    /** Returns whether debug messages are enabled. */
    protected boolean isDebug() { return debug; }

    /**
     * Sets whether calls to {@link #debug(String)} should emit messages.
     *
     * @param newDebug whether debug logging is enabled
     */
    protected void setDebug(boolean newDebug) { debug = newDebug; }

    /**
     * Loads this sub-plugin's settings from the owning plugin's configuration.
     * Called during initial enable and before every reload lifecycle decision.
     * <br>
     * <br>
     * Be sure to call {@link #setEnabled(boolean)} and {@link #setDebug(boolean)}.
     */
    protected abstract void loadConfig();

    /**
     * Called when the main TuffX plugin reloads. Reloads the sub-plugin automatically and
     * handles changes in enabled configuration, starting or stopping the sub-plugin; otherwise
     * it calls {@link #reload()} to rebuild its running resources.
     * <br>
     * <br>
     * Avoid overriding this method.
     */
	public void onTuffXReload() {
        loadConfig();
        if (!isEnabled()) {
            if (activationComplete) {
                disable();
                info(name + " is now disabled.");
            }
            return;
        } else if (!activationComplete) {
            enable();
            return;
        }
        reload();
        info(name + " reloaded.");
	}

    /**
     * Rebuilds resources while the sub-plugin remains enabled. The default sequence
     * is {@link #shutdown()} followed by {@link #startup()}; listeners and channels
     * remain registered, and the enable/disable hooks are not called.
     * <br>
     * <br>
     * Override this method to update runtime resources if needed. Be sure to run {@code super.reload()}
     */
    protected void reload() {
        shutdown();
        try {
            startup();
        } catch (RuntimeException | Error failure) {
            try {
                disable();
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Performs the initial lifecycle step: saves/copies default configuration,
     * loads settings, and enables this sub-plugin if its configuration allows it.
     * <br>
     * <br>
     * When overriding, be sure to call {@code super.onTuffXEnable()} after performing initial setup.
     */
	public void onTuffXEnable() {
		plugin.saveDefaultConfig();
        plugin.getConfig().options().copyDefaults(true);
        loadConfig();
        if (isEnabled()) enable();
	}

    /**
     * Starts the sub-plugin in this order: {@link #startup()}, event and plugin
     * channel registration, then {@link #onEnable()}.
     * <br>
     * <br>
     * Avoid overriding this method; override {@link #onEnable()} instead.
     */
    protected void enable() {
        try {
            startup();
        } catch (RuntimeException | Error failure) {
            try {
                shutdown();
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        activationComplete = true;

		if (listenerEnabled) plugin.getServer().getPluginManager().registerEvents((listener == null) ? this : listener, plugin);

		if (clientBoundChannel != null) plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, clientBoundChannel);
		if (serverBoundChannel != null) plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, serverBoundChannel, this);

        onEnable();

		info(name + " has been enabled.");
	}

    /**
     * Optional hook called after startup and listener/channel registration.
     * Use it for enable-only setup that depends on those resources being active.
     */
    protected void onEnable() {}

    /**
     * Creates or initializes resources needed while this sub-plugin is running.
     * Called before listeners/channels are registered on enable, and after
     * {@link #shutdown()} during a reload.
     */
	protected void startup() {};

    /**
     * Stops this sub-plugin if its configured enabled state is true. Called by the
     * owning plugin during its shutdown.
     * <br>
     * <br>
     * If overriding, be sure to call {@code super.onTuffXDisable()} after performing any cleanup.
     */
	public void onTuffXDisable() {
		if (activationComplete) disable();
	}

    /**
     * Stops the sub-plugin in this order: unregister event listeners and plugin
     * channels, call {@link #onDisable()}, then call {@link #shutdown()}.
     * <br>
     * <br>
     * Avoid overriding this method; override {@link #onDisable()} instead.
     */
	private void disable() {
		if (listenerEnabled) HandlerList.unregisterAll((listener == null) ? this : listener);

		if (clientBoundChannel != null) plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, clientBoundChannel);
		if (serverBoundChannel != null) plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, serverBoundChannel);

        try {
            onDisable();
        } finally {
            try {
                shutdown();
            } finally {
                activationComplete = false;
            }
        }

		info(name + " has been disabled.");
	}

    /**
     * Optional hook called after listeners/channels are unregistered and before
     * {@link #shutdown()}. Use it for cleanup that should precede resource shutdown.
     */
    protected void onDisable() {}

    /**
     * Releases resources created by {@link #startup()}. Called after {@link #onDisable()}
     * when stopping, or before {@link #startup()} during a reload.
     */
	protected void shutdown() {};

    /** Logs a debug message only when debug logging is enabled. */
    public void debug(String m) { if (debug) plugin.getLogger().info("[%s-Debug] %s".formatted(name, m)); }

    /** Logs a message and its associated exception using this sub-plugin's name. */
    public void log(Level level, String msg, Throwable e) { plugin.getLogger().log(level, "[%s] %s".formatted(name, msg), e); }

    /** Logs a message using this sub-plugin's name. */
    public void log(Level level, String msg) { plugin.getLogger().log(level, "[%s] %s".formatted(name, msg)); }

    /** Logs an informational message. */
    public void info(String msg) { log(Level.INFO, msg); }

    /** Logs a severe message. */
    public void severe(String msg) { log(Level.SEVERE, msg); }
}
