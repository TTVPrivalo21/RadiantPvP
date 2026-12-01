package dev.privalo.pvp.stats;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Durations;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Cache of online players' stats. Every disk access runs on one dedicated thread, so reads and writes
 * are ordered and never block the main thread (except the bounded wait for players already online on enable).
 */
public final class StatsManager implements Listener {

    private final RadiantPvP plugin;
    private final Map<UUID, PlayerStats> cache = new HashMap<>();
    private final Map<UUID, PlayerStats> preloaded = new ConcurrentHashMap<>();
    private ExecutorService executor;
    private StatsStorage storage;
    private BukkitTask flushTask;

    public StatsManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public void start() {
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "RadiantPvP-Stats");
            thread.setDaemon(true);
            return thread;
        });
        String type = plugin.getConfig().getString("storage.type", "sqlite").toLowerCase(Locale.ROOT);
        StatsStorage chosen = type.equals("yaml") ? yaml() : new SqliteStorage(new File(plugin.getDataFolder(), "stats.db"));
        storage = openOrFallback(chosen);
        plugin.getLogger().info("Estadísticas: almacenamiento " + storage.name() + ".");
        for (Player player : Bukkit.getOnlinePlayers()) {
            cache.put(player.getUniqueId(), loadBlocking(player));
        }
        scheduleFlush();
    }

    /** Re-reads the flush interval (storage type changes need a restart). */
    public void reload() {
        scheduleFlush();
    }

    private void scheduleFlush() {
        if (flushTask != null) {
            flushTask.cancel();
        }
        long ticks = Math.max(200, Durations.ticks(plugin.getConfig().getString("storage.save-interval", "60s"), 1200));
        flushTask = Bukkit.getScheduler().runTaskTimer(plugin, this::flush, ticks, ticks);
    }

    private YamlStorage yaml() {
        return new YamlStorage(new File(plugin.getDataFolder(), "data/stats.yml"));
    }

    private StatsStorage openOrFallback(StatsStorage chosen) {
        try {
            executor.submit(() -> {
                chosen.open();
                return null;
            }).get(15, TimeUnit.SECONDS);
            return chosen;
        } catch (Exception ex) {
            if (chosen instanceof YamlStorage) {
                throw new IllegalStateException("No se pudo abrir data/stats.yml: " + ex.getMessage(), ex);
            }
            plugin.getLogger().warning("SQLite no disponible (" + rootMessage(ex) + "); se usa YAML como respaldo.");
            chosen.close();
            YamlStorage fallback = yaml();
            try {
                executor.submit(() -> {
                    fallback.open();
                    return null;
                }).get(15, TimeUnit.SECONDS);
            } catch (Exception yamlError) {
                throw new IllegalStateException("No se pudo abrir data/stats.yml: " + yamlError.getMessage(), yamlError);
            }
            return fallback;
        }
    }

    public String storageName() {
        return storage == null ? "?" : storage.name();
    }

    /** The open stats backend (clans reuse its SQLite connection). */
    public StatsStorage storage() {
        return storage;
    }

    /** Runs a task on the single storage thread (ignored after shutdown). */
    public void async(Runnable task) {
        if (executor != null && !executor.isShutdown()) {
            executor.execute(task);
        }
    }

    /** Runs a task on the storage thread and waits for it (startup only). */
    public <T> T blocking(java.util.concurrent.Callable<T> task) throws Exception {
        return executor.submit(task).get(15, TimeUnit.SECONDS);
    }

    /** Cached stats of an online player, or null. */
    public PlayerStats cached(UUID uuid) {
        return cache.get(uuid);
    }

    private PlayerStats fresh(UUID uuid, String name) {
        return new PlayerStats(uuid, name, plugin.getConfig().getInt("elo.start", 1000),
                plugin.getConfig().getBoolean("hud.default-enabled", true));
    }

    private PlayerStats loadBlocking(Player player) {
        UUID uuid = player.getUniqueId();
        try {
            Future<PlayerStats> future = executor.submit(() -> storage.load(uuid));
            PlayerStats stats = future.get(5, TimeUnit.SECONDS);
            if (stats != null) {
                stats.name(player.getName());
                return stats;
            }
        } catch (Exception ex) {
            plugin.getLogger().warning("No se pudieron cargar las estadísticas de " + player.getName() + ": " + rootMessage(ex));
        }
        return fresh(uuid, player.getName());
    }

    /** Stats of an online player (always present after join). */
    public PlayerStats get(Player player) {
        PlayerStats stats = cache.get(player.getUniqueId());
        if (stats == null) {
            stats = loadBlocking(player);
            cache.put(player.getUniqueId(), stats);
        }
        return stats;
    }

    public Collection<PlayerStats> online() {
        return cache.values();
    }

    /** Changes the stats of any player: directly when online, otherwise load → change → save on the stats thread. */
    public void modify(UUID uuid, String name, Consumer<PlayerStats> change) {
        PlayerStats cached = cache.get(uuid);
        if (cached != null) {
            change.accept(cached);
            return;
        }
        int startElo = plugin.getConfig().getInt("elo.start", 1000);
        boolean hud = plugin.getConfig().getBoolean("hud.default-enabled", true);
        executor.execute(() -> {
            try {
                PlayerStats stats = storage.load(uuid);
                if (stats == null) {
                    stats = new PlayerStats(uuid, name, startElo, hud);
                }
                change.accept(stats);
                storage.saveAll(List.of(stats));
            } catch (Exception ex) {
                plugin.getLogger().log(Level.WARNING, "No se pudieron actualizar las estadísticas de " + name, ex);
            }
        });
    }

    /** Looks a player up by name (online first, then storage); the callback runs on the main thread (null = unknown). */
    public void lookup(String name, Consumer<PlayerStats> callback) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            callback.accept(get(online).copy());
            return;
        }
        executor.execute(() -> {
            PlayerStats found;
            try {
                found = storage.findByName(name);
            } catch (Exception ex) {
                plugin.getLogger().warning("Error buscando estadísticas de " + name + ": " + rootMessage(ex));
                found = null;
            }
            PlayerStats result = found;
            runSync(() -> callback.accept(result));
        });
    }

    /** Ranking: pending changes are written first so the result includes them. */
    public void top(TopStat stat, int limit, Consumer<List<PlayerStats>> callback) {
        List<PlayerStats> pending = snapshotDirty();
        executor.execute(() -> {
            List<PlayerStats> result;
            try {
                storage.saveAll(pending);
                result = storage.top(stat, limit);
            } catch (Exception ex) {
                plugin.getLogger().warning("Error calculando el top: " + rootMessage(ex));
                result = List.of();
            }
            List<PlayerStats> finalResult = result;
            runSync(() -> callback.accept(finalResult));
        });
    }

    /** Writes every changed online entry asynchronously. */
    public void flush() {
        List<PlayerStats> pending = snapshotDirty();
        if (pending.isEmpty() || executor.isShutdown()) {
            return;
        }
        executor.execute(() -> save(pending));
    }

    private List<PlayerStats> snapshotDirty() {
        List<PlayerStats> list = new ArrayList<>();
        for (PlayerStats stats : cache.values()) {
            if (stats.dirty()) {
                list.add(stats.copy());
                stats.clean();
            }
        }
        return list;
    }

    private void save(List<PlayerStats> list) {
        try {
            storage.saveAll(list);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "No se pudieron guardar las estadísticas", ex);
        }
    }

    public void shutdown() {
        if (flushTask != null) {
            flushTask.cancel();
            flushTask = null;
        }
        if (executor == null) {
            return;
        }
        List<PlayerStats> all = new ArrayList<>();
        for (PlayerStats stats : cache.values()) {
            all.add(stats.copy());
        }
        executor.execute(() -> save(all));
        executor.execute(storage::close);
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("El guardado de estadísticas tardó demasiado al apagar.");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        cache.clear();
    }

    /**
     * ELO change for a winner/loser pair (standard formula, K from config.yml). Returns {winnerDelta, loserDelta}
     * and applies it; {0, 0} when ELO is disabled.
     */
    public int[] applyElo(PlayerStats winner, PlayerStats loser) {
        int delta = eloDelta(winner.elo(), loser.elo());
        int winnerOld = winner.elo();
        int loserOld = loser.elo();
        winner.elo(winnerOld + delta);
        loser.elo(Math.max(eloMinimum(), loserOld - delta));
        return new int[]{winner.elo() - winnerOld, loser.elo() - loserOld};
    }

    /** Points the winner gains (and the loser loses) for this pair; 0 when ELO is disabled. */
    public int eloDelta(int winnerElo, int loserElo) {
        if (!plugin.getConfig().getBoolean("elo.enabled", true)) {
            return 0;
        }
        return eloDelta(plugin.getConfig().getDouble("elo.k-factor", 32), winnerElo, loserElo);
    }

    /** Thread-safe variant with an explicit K factor. */
    public static int eloDelta(double k, int winnerElo, int loserElo) {
        double expected = 1.0 / (1.0 + Math.pow(10, (loserElo - winnerElo) / 400.0));
        return (int) Math.max(1, Math.round(k * (1 - expected)));
    }

    public int eloMinimum() {
        return plugin.getConfig().getInt("elo.minimum", 100);
    }

    public static String signed(int value) {
        return value >= 0 ? "+" + value : String.valueOf(value);
    }

    private void runSync(Runnable runnable) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, runnable);
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED || executor == null || executor.isShutdown()) {
            return;
        }
        UUID uuid = event.getUniqueId();
        try {
            PlayerStats stats = executor.submit(() -> storage.load(uuid)).get(10, TimeUnit.SECONDS);
            preloaded.put(uuid, stats != null ? stats : fresh(uuid, event.getName()));
        } catch (Exception ex) {
            plugin.getLogger().warning("No se pudieron precargar las estadísticas de " + event.getName() + ": " + rootMessage(ex));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PlayerStats stats = preloaded.remove(player.getUniqueId());
        if (stats == null) {
            stats = loadBlocking(player);
        }
        stats.name(player.getName());
        cache.put(player.getUniqueId(), stats);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        PlayerStats stats = cache.remove(event.getPlayer().getUniqueId());
        if (stats != null && executor != null && !executor.isShutdown()) {
            PlayerStats copy = stats.copy();
            executor.execute(() -> save(List.of(copy)));
        }
    }
}
