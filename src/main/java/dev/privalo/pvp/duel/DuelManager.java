package dev.privalo.pvp.duel;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.stats.StatsManager;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.Locs;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Rewards;
import dev.privalo.pvp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Duel requests (1v1, 2v2, FFA), arenas, kits, countdown, eliminations, results and state restoration. */
public final class DuelManager implements Listener {

    public enum Mode {
        ONE_V_ONE("1v1"), TWO_V_TWO("2v2"), FFA("FFA");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private enum State { COUNTDOWN, FIGHT, ENDING }

    private static final class Request {
        private final int id;
        private final UUID sender;
        private final Mode mode;
        private final List<List<UUID>> teams;
        private final String kit;
        private final Set<UUID> pending = new HashSet<>();
        private BukkitTask timeout;

        private Request(int id, UUID sender, Mode mode, List<List<UUID>> teams, String kit) {
            this.id = id;
            this.sender = sender;
            this.mode = mode;
            this.teams = teams;
            this.kit = kit;
        }

        private Set<UUID> everyone() {
            Set<UUID> all = new LinkedHashSet<>();
            for (List<UUID> team : teams) {
                all.addAll(team);
            }
            return all;
        }
    }

    private static final class Duel {
        private final Mode mode;
        private final Arena arena;
        private final String kit;
        private final List<List<UUID>> teams;
        private final Map<UUID, PlayerSnapshot> snapshots = new LinkedHashMap<>();
        private final Map<UUID, String> names = new HashMap<>();
        private final Set<UUID> alive = new HashSet<>();
        private State state = State.COUNTDOWN;
        private int countdown;
        private long fightStarted;
        private BukkitTask task;

        private Duel(Mode mode, Arena arena, String kit, List<List<UUID>> teams) {
            this.mode = mode;
            this.arena = arena;
            this.kit = kit;
            this.teams = teams;
        }

        private int teamOf(UUID uuid) {
            for (int i = 0; i < teams.size(); i++) {
                if (teams.get(i).contains(uuid)) {
                    return i;
                }
            }
            return -1;
        }
    }

    private final RadiantPvP plugin;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    private final Map<Integer, Request> requests = new LinkedHashMap<>();
    private final Map<UUID, Duel> duels = new HashMap<>();
    private final Map<UUID, PlayerSnapshot> pendingRestore = new HashMap<>();
    private final DuelRecovery recovery;
    private final DuelGuard guard;
    private int nextId = 1;

    public DuelManager(RadiantPvP plugin) {
        this.plugin = plugin;
        this.recovery = new DuelRecovery(plugin);
        this.guard = new DuelGuard(plugin, this);
    }

    /** Listener that keeps the items of a duel inside the duel. */
    public Listener guard() {
        return guard;
    }

    /** Running duel of a player as an opaque token, or null. */
    Object duelOf(UUID uuid) {
        return duels.get(uuid);
    }

    /** Gives a player back what they had; the copy on disk goes away only once the player is saved. */
    private void giveBack(Player player, PlayerSnapshot snapshot, boolean teleport) {
        snapshot.restore(player, teleport);
        player.saveData();
        recovery.delete(player.getUniqueId());
    }

    private YamlConfiguration config() {
        return plugin.duelsConfig();
    }

    public void reload() {
        kits.clear();
        ConfigurationSection kitSection = config().getConfigurationSection("kits");
        if (kitSection != null) {
            for (String name : kitSection.getKeys(false)) {
                ConfigurationSection section = kitSection.getConfigurationSection(name);
                if (section != null && !name.equalsIgnoreCase(Kit.INVENTORY)) {
                    kits.put(name.toLowerCase(Locale.ROOT), Kit.load(name, section, plugin.getLogger()));
                }
            }
        }
        Set<String> busy = new HashSet<>();
        for (Duel duel : duels.values()) {
            busy.add(duel.arena.name().toLowerCase(Locale.ROOT));
        }
        Map<String, Arena> previous = new HashMap<>(arenas);
        arenas.clear();
        ConfigurationSection arenaSection = config().getConfigurationSection("arenas");
        if (arenaSection != null) {
            for (String name : arenaSection.getKeys(false)) {
                String key = name.toLowerCase(Locale.ROOT);
                // an arena in use keeps its object so the running duel can free it later
                Arena arena = busy.contains(key) && previous.containsKey(key) ? previous.get(key) : new Arena(name);
                arena.spawns().clear();
                for (String raw : arenaSection.getStringList(name + ".spawns")) {
                    Location location = Locs.parse(raw);
                    if (location == null) {
                        plugin.getLogger().warning("duels.yml: punto inválido o mundo no cargado en arena '" + name + "': " + raw);
                    } else {
                        arena.spawns().add(location);
                    }
                }
                arenas.put(key, arena);
            }
        }
    }

    // ── queries ──

    public boolean inDuel(Player player) {
        return duels.containsKey(player.getUniqueId());
    }

    public boolean inDuel(UUID uuid) {
        return duels.containsKey(uuid);
    }

    public List<String> kitNames() {
        List<String> names = new ArrayList<>();
        names.add(Kit.INVENTORY);
        for (Kit kit : kits.values()) {
            names.add(kit.name());
        }
        return names;
    }

    public boolean isKit(String name) {
        return name != null && (name.equalsIgnoreCase(Kit.INVENTORY) || kits.containsKey(name.toLowerCase(Locale.ROOT)));
    }

    public List<String> arenaNames() {
        List<String> names = new ArrayList<>();
        for (Arena arena : arenas.values()) {
            names.add(arena.name() + "(" + arena.spawns().size() + (arena.inUse() ? ",en uso" : "") + ")");
        }
        return names;
    }

    public List<String> arenaKeys() {
        List<String> names = new ArrayList<>();
        for (Arena arena : arenas.values()) {
            names.add(arena.name());
        }
        return names;
    }

    private boolean busy(Player player) {
        return inDuel(player) || (!config().getBoolean("allow-while-tagged", false) && plugin.combat().isTagged(player));
    }

    // ── requests ──

    /** Sends a challenge. {@code teams} holds the sender in the first team. */
    public void request(Player sender, Mode mode, List<List<Player>> teams, String kitName) {
        String kit = kitName == null ? config().getString("default-kit", Kit.INVENTORY) : kitName;
        if (!isKit(kit)) {
            plugin.msg().send(sender, "duel-unknown-kit", "kit", Text.escape(kit));
            return;
        }
        Set<UUID> seen = new HashSet<>();
        List<List<UUID>> ids = new ArrayList<>();
        for (List<Player> team : teams) {
            List<UUID> teamIds = new ArrayList<>();
            for (Player player : team) {
                if (!seen.add(player.getUniqueId())) {
                    plugin.msg().send(sender, player.equals(sender) ? "duel-self" : "duel-duplicate");
                    return;
                }
                if (busy(player)) {
                    plugin.msg().send(sender, "duel-busy", "player", player.getName());
                    return;
                }
                teamIds.add(player.getUniqueId());
            }
            ids.add(teamIds);
        }
        int needed = mode == Mode.FFA ? seen.size() : ids.size();
        if (freeArena(needed) == null) {
            plugin.msg().send(sender, "duel-no-arena", "needed", String.valueOf(needed));
            return;
        }
        Request request = new Request(nextId++, sender.getUniqueId(), mode, ids, kit);
        request.pending.addAll(seen);
        request.pending.remove(sender.getUniqueId());
        requests.put(request.id, request);
        long timeout = Durations.ticks(config().getString("request-timeout", "60s"), 1200);
        request.timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (requests.remove(request.id) != null) {
                notifyAll(request, "duel-expired");
            }
        }, timeout);
        String time = Text.time(timeout / 20);
        String players = describe(ids);
        for (UUID uuid : request.pending) {
            Player invited = Bukkit.getPlayer(uuid);
            if (invited != null) {
                plugin.msg().send(invited, "duel-invite", "sender", sender.getName(), "mode", mode.label(), "kit", Text.escape(kit),
                        "players", players, "id", String.valueOf(request.id), "time", time);
                Fx.sound(invited, "block.note_block.pling:1:1.4");
            }
        }
        plugin.msg().send(sender, "duel-sent", "mode", mode.label(), "kit", Text.escape(kit), "time", time);
    }

    private String describe(List<List<UUID>> teams) {
        List<String> parts = new ArrayList<>();
        for (List<UUID> team : teams) {
            List<String> names = new ArrayList<>();
            for (UUID uuid : team) {
                Player player = Bukkit.getPlayer(uuid);
                names.add(player == null ? "?" : player.getName());
            }
            parts.add(String.join(", ", names));
        }
        return String.join(teams.size() == 2 ? " vs " : " · ", parts);
    }

    private Request findRequest(Player player, Integer id) {
        if (id != null) {
            Request request = requests.get(id);
            return request != null && request.everyone().contains(player.getUniqueId()) ? request : null;
        }
        Request found = null;
        for (Request request : requests.values()) {
            if (request.pending.contains(player.getUniqueId())) {
                found = request;
            }
        }
        return found;
    }

    public void accept(Player player, Integer id) {
        Request request = findRequest(player, id);
        if (request == null || !request.pending.remove(player.getUniqueId())) {
            plugin.msg().send(player, "duel-no-request");
            return;
        }
        int total = request.everyone().size() - 1;
        notifyAll(request, "duel-accepted", "player", player.getName(), "accepted", String.valueOf(total - request.pending.size()),
                "total", String.valueOf(total));
        if (request.pending.isEmpty()) {
            requests.remove(request.id);
            request.timeout.cancel();
            start(request);
        }
    }

    public void deny(Player player, Integer id) {
        Request request = findRequest(player, id);
        if (request == null) {
            plugin.msg().send(player, "duel-no-request");
            return;
        }
        requests.remove(request.id);
        request.timeout.cancel();
        notifyAll(request, "duel-denied", "player", player.getName());
    }

    public void cancel(Player sender) {
        boolean any = false;
        for (Request request : new ArrayList<>(requests.values())) {
            if (request.sender.equals(sender.getUniqueId())) {
                requests.remove(request.id);
                request.timeout.cancel();
                notifyAll(request, "duel-cancelled");
                any = true;
            }
        }
        if (!any) {
            plugin.msg().send(sender, "duel-no-request");
        }
    }

    private void notifyAll(Request request, String key, String... kv) {
        for (UUID uuid : request.everyone()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                plugin.msg().send(player, key, kv);
            }
        }
    }

    // ── arenas ──

    private Arena freeArena(int spawnsNeeded) {
        List<Arena> free = new ArrayList<>();
        for (Arena arena : arenas.values()) {
            if (!arena.inUse() && arena.spawns().size() >= spawnsNeeded) {
                free.add(arena);
            }
        }
        return free.isEmpty() ? null : free.get(ThreadLocalRandom.current().nextInt(free.size()));
    }

    public boolean createArena(String name) {
        if (arenas.containsKey(name.toLowerCase(Locale.ROOT))) {
            return false;
        }
        config().set("arenas." + name + ".spawns", new ArrayList<String>());
        plugin.saveDuelsConfig();
        reload();
        return true;
    }

    /** Adds the location as a spawn; returns its 1-based index or -1 when the arena does not exist. */
    public int addSpawn(String name, Location location) {
        Arena arena = arenas.get(name.toLowerCase(Locale.ROOT));
        if (arena == null) {
            return -1;
        }
        List<String> spawns = new ArrayList<>(config().getStringList("arenas." + arena.name() + ".spawns"));
        spawns.add(Locs.serialize(location));
        config().set("arenas." + arena.name() + ".spawns", spawns);
        plugin.saveDuelsConfig();
        reload();
        return spawns.size();
    }

    /** 0 = ok, 1 = unknown, 2 = in use. */
    public int clearSpawns(String name) {
        Arena arena = arenas.get(name.toLowerCase(Locale.ROOT));
        if (arena == null) {
            return 1;
        }
        if (arena.inUse()) {
            return 2;
        }
        config().set("arenas." + arena.name() + ".spawns", new ArrayList<String>());
        plugin.saveDuelsConfig();
        reload();
        return 0;
    }

    /** 0 = ok, 1 = unknown, 2 = in use. */
    public int deleteArena(String name) {
        Arena arena = arenas.get(name.toLowerCase(Locale.ROOT));
        if (arena == null) {
            return 1;
        }
        if (arena.inUse()) {
            return 2;
        }
        config().set("arenas." + arena.name(), null);
        plugin.saveDuelsConfig();
        reload();
        return 0;
    }

    public Location arenaSpawn(String name) {
        Arena arena = arenas.get(name.toLowerCase(Locale.ROOT));
        return arena == null || arena.spawns().isEmpty() ? null : arena.spawns().get(0);
    }

    public boolean arenaExists(String name) {
        return arenas.containsKey(name.toLowerCase(Locale.ROOT));
    }

    // ── duel lifecycle ──

    private void start(Request request) {
        List<Player> players = new ArrayList<>();
        for (UUID uuid : request.everyone()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || busy(player)) {
                notifyAll(request, "duel-busy", "player", player == null ? "?" : player.getName());
                return;
            }
            players.add(player);
        }
        int needed = request.mode == Mode.FFA ? players.size() : request.teams.size();
        Arena arena = freeArena(needed);
        if (arena == null) {
            notifyAll(request, "duel-no-arena", "needed", String.valueOf(needed));
            return;
        }
        Map<UUID, PlayerSnapshot> snapshots = new HashMap<>();
        for (Player player : players) {
            // returns the items of the cursor and of open menus to the inventory before copying it
            player.closeInventory();
            PlayerSnapshot snapshot = new PlayerSnapshot(player);
            if (!recovery.save(player.getUniqueId(), snapshot)) {
                snapshots.keySet().forEach(recovery::delete);
                notifyAll(request, "duel-cancelled");
                return;
            }
            snapshots.put(player.getUniqueId(), snapshot);
        }
        arena.inUse(true);
        Duel duel = new Duel(request.mode, arena, request.kit, request.teams);
        Kit kit = kits.get(request.kit.toLowerCase(Locale.ROOT));
        int ffaIndex = 0;
        for (Player player : players) {
            plugin.combat().untag(player, false);
            duel.snapshots.put(player.getUniqueId(), snapshots.get(player.getUniqueId()));
            duel.names.put(player.getUniqueId(), player.getName());
            duel.alive.add(player.getUniqueId());
            duels.put(player.getUniqueId(), duel);
            PlayerSnapshot.prepare(player);
            if (kit != null) {
                kit.apply(player);
            }
            int spawnIndex = request.mode == Mode.FFA ? ffaIndex++ : duel.teamOf(player.getUniqueId());
            player.teleport(arena.spawns().get(spawnIndex % arena.spawns().size()));
            plugin.msg().send(player, "duel-starting", "arena", arena.name(), "mode", request.mode.label(), "kit", Text.escape(request.kit));
        }
        duel.countdown = Math.max(0, config().getInt("countdown", 5));
        duel.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(duel), 0L, 20L);
    }

    private void tick(Duel duel) {
        if (duel.state == State.COUNTDOWN) {
            if (duel.countdown > 0) {
                for (Player player : online(duel)) {
                    player.showTitle(Title.title(Text.parse(Messages.apply(plugin.msg().raw("duel-countdown-title"),
                            "seconds", String.valueOf(duel.countdown))), Text.parse(plugin.msg().raw("duel-countdown-subtitle")),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
                    Fx.sound(player, "block.note_block.hat:1:" + (duel.countdown <= 3 ? "1.6" : "1.2"));
                }
                duel.countdown--;
                return;
            }
            duel.state = State.FIGHT;
            duel.fightStarted = System.currentTimeMillis();
            for (Player player : online(duel)) {
                player.showTitle(Title.title(Text.parse(plugin.msg().raw("duel-fight-title")), Component.empty(),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
                Fx.sound(player, "entity.ender_dragon.growl:0.6:1.6");
            }
            return;
        }
        if (duel.state == State.FIGHT) {
            long max = Durations.millis(config().getString("max-duration", "5m"), 300_000);
            if (max > 0 && System.currentTimeMillis() - duel.fightStarted > max) {
                end(duel, -1);
            }
        }
    }

    private List<Player> online(Duel duel) {
        List<Player> list = new ArrayList<>();
        for (UUID uuid : duel.snapshots.keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                list.add(player);
            }
        }
        return list;
    }

    private void eliminate(Duel duel, Player victim, Player killer, boolean dead) {
        if (!duel.alive.remove(victim.getUniqueId())) {
            return;
        }
        String by = killer == null ? "" : Messages.apply(plugin.msg().raw("duel-eliminated-by"), "killer", killer.getName());
        for (Player player : online(duel)) {
            plugin.msg().send(player, "duel-eliminated", "player", victim.getName(), "by", by);
        }
        Fx.dust(victim.getLocation().add(0, 1, 0), Fx.RED, 1.8f, 30, 0.5);
        Fx.sound(victim.getLocation(), "entity.player.death:1:0.9");
        if (!dead && victim.isOnline()) {
            victim.setFireTicks(0);
            victim.setGameMode(GameMode.SPECTATOR);
        }
        Set<Integer> aliveTeams = new HashSet<>();
        for (UUID uuid : duel.alive) {
            aliveTeams.add(duel.mode == Mode.FFA ? new ArrayList<>(duel.snapshots.keySet()).indexOf(uuid) : duel.teamOf(uuid));
        }
        if (aliveTeams.size() <= 1 && duel.state != State.ENDING) {
            end(duel, aliveTeams.isEmpty() ? -1 : aliveTeams.iterator().next());
        }
    }

    /** Ends the duel; {@code winner} is a team index (or FFA player index), -1 for a draw. */
    private void end(Duel duel, int winner) {
        duel.state = State.ENDING;
        if (duel.task != null) {
            duel.task.cancel();
        }
        List<UUID> order = new ArrayList<>(duel.snapshots.keySet());
        List<UUID> winners = new ArrayList<>();
        if (winner >= 0) {
            if (duel.mode == Mode.FFA) {
                winners.add(order.get(winner));
            } else {
                winners.addAll(duel.teams.get(winner));
            }
        }
        List<UUID> losers = new ArrayList<>(order);
        losers.removeAll(winners);
        if (winners.isEmpty()) {
            for (Player player : online(duel)) {
                plugin.msg().send(player, "duel-draw", "arena", duel.arena.name());
            }
        } else {
            results(duel, winners, losers);
        }
        long delay = Durations.ticks(config().getString("end-delay", "3s"), 60);
        Bukkit.getScheduler().runTaskLater(plugin, () -> finish(duel), delay);
    }

    private void results(Duel duel, List<UUID> winners, List<UUID> losers) {
        StatsManager stats = plugin.stats();
        for (UUID uuid : winners) {
            stats.modify(uuid, duel.names.get(uuid), PlayerStats::addDuelWin);
        }
        for (UUID uuid : losers) {
            stats.modify(uuid, duel.names.get(uuid), PlayerStats::addDuelLoss);
        }
        if (duel.mode == Mode.ONE_V_ONE && config().getBoolean("elo", true)) {
            Player winner = Bukkit.getPlayer(winners.get(0));
            Player loser = losers.isEmpty() ? null : Bukkit.getPlayer(losers.get(0));
            if (winner != null && loser != null) {
                PlayerStats ws = stats.get(winner);
                PlayerStats ls = stats.get(loser);
                int[] change = stats.applyElo(ws, ls);
                plugin.msg().send(winner, "duel-elo", "elo_change", StatsManager.signed(change[0]), "elo", String.valueOf(ws.elo()));
                plugin.msg().send(loser, "duel-elo", "elo_change", StatsManager.signed(change[1]), "elo", String.valueOf(ls.elo()));
            }
        }
        plugin.clans().recordDuelWin(winners);
        ConfigurationSection reward = config().getConfigurationSection("reward");
        for (UUID uuid : winners) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                Rewards.give(plugin, player, reward);
                player.showTitle(Title.title(Text.parse(plugin.msg().raw("duel-win-title")), Component.empty()));
                Fx.sound(player, "ui.toast.challenge_complete:0.8:1.2");
            }
        }
        for (UUID uuid : losers) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.showTitle(Title.title(Text.parse(plugin.msg().raw("duel-lose-title")), Component.empty()));
            }
        }
        String[] kv = {"winners", names(duel, winners), "losers", names(duel, losers), "mode", duel.mode.label(), "arena", duel.arena.name()};
        if (config().getBoolean("broadcast-result", true)) {
            plugin.msg().broadcast("duel-won", kv);
        } else {
            for (Player player : online(duel)) {
                plugin.msg().send(player, "duel-won", kv);
            }
        }
    }

    private static String names(Duel duel, Collection<UUID> uuids) {
        List<String> names = new ArrayList<>();
        for (UUID uuid : uuids) {
            names.add(duel.names.getOrDefault(uuid, "?"));
        }
        return String.join(", ", names);
    }

    /** Restores everyone and frees the arena. */
    private void finish(Duel duel) {
        for (Map.Entry<UUID, PlayerSnapshot> entry : duel.snapshots.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                if (player.isDead()) {
                    pendingRestore.put(entry.getKey(), entry.getValue());
                } else {
                    giveBack(player, entry.getValue(), true);
                }
            }
            // after giving everything back: until then the guard still protects this player's items
            duels.remove(entry.getKey());
        }
        duel.snapshots.clear();
        guard.clean(duel);
        duel.arena.inUse(false);
    }

    /** Ends every duel at once (plugin disable): everyone gets their state back immediately. */
    public void shutdown() {
        Set<Duel> running = new HashSet<>(duels.values());
        for (Duel duel : running) {
            if (duel.task != null) {
                duel.task.cancel();
            }
            for (Map.Entry<UUID, PlayerSnapshot> entry : duel.snapshots.entrySet()) {
                Player player = Bukkit.getPlayer(entry.getKey());
                // dead players keep their copy on disk and get it back when they join again
                if (player != null && !player.isDead()) {
                    giveBack(player, entry.getValue(), true);
                }
            }
            guard.clean(duel);
            duel.arena.inUse(false);
        }
        duels.clear();
        for (Request request : requests.values()) {
            request.timeout.cancel();
        }
        requests.clear();
    }

    // ── listeners ──

    private static Player damager(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return event.getDamageSource().getCausingEntity() instanceof Player player ? player : null;
    }

    private static boolean holdsTotem(Player player) {
        PlayerInventory inventory = player.getInventory();
        return inventory.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || inventory.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Player attacker = event instanceof EntityDamageByEntityEvent byEntity ? damager(byEntity) : null;
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Duel duel = duels.get(victim.getUniqueId());
        Duel attackerDuel = attacker == null ? null : duels.get(attacker.getUniqueId());
        if (duel == null) {
            if (attackerDuel != null && !attacker.equals(victim)) {
                // duelists cannot hurt outsiders
                event.setCancelled(true);
            }
            return;
        }
        if (duel.state != State.FIGHT || !duel.alive.contains(victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (attacker != null && !attacker.equals(victim)) {
            if (attackerDuel != duel || !duel.alive.contains(attacker.getUniqueId())) {
                event.setCancelled(true);
                return;
            }
            if (duel.mode != Mode.FFA && duel.teamOf(attacker.getUniqueId()) == duel.teamOf(victim.getUniqueId())) {
                event.setCancelled(true);
                return;
            }
        }
        if (event.getFinalDamage() >= victim.getHealth() + victim.getAbsorptionAmount() && !holdsTotem(victim)) {
            event.setCancelled(true);
            eliminate(duel, victim, attacker != null && !attacker.equals(victim) ? attacker : null, false);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Duel duel = duels.get(victim.getUniqueId());
        if (duel == null) {
            return;
        }
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        Player killer = victim.getKiller();
        eliminate(duel, victim, killer != null && duels.get(killer.getUniqueId()) == duel ? killer : null, true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        PlayerSnapshot snapshot = pendingRestore.remove(player.getUniqueId());
        if (snapshot == null && !inDuel(player)) {
            snapshot = recovery.load(player.getUniqueId()); // died before a plugin reload
        }
        PlayerSnapshot saved = snapshot;
        if (saved == null) {
            Duel duel = duels.get(player.getUniqueId());
            if (duel != null && duel.state != State.ENDING) {
                event.setRespawnLocation(duel.arena.spawns().get(0));
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && duels.get(player.getUniqueId()) == duel) {
                        player.setGameMode(GameMode.SPECTATOR);
                    }
                });
            } else if (duel != null) {
                // the duel is ending: restore as soon as it finishes for this player
                Location back = duel.snapshots.get(player.getUniqueId()).location();
                if (back != null) {
                    event.setRespawnLocation(back);
                }
            }
            return;
        }
        if (saved.location() != null) {
            event.setRespawnLocation(saved.location());
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                giveBack(player, saved, false);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Duel duel = duels.get(event.getPlayer().getUniqueId());
        if (duel == null || duel.state != State.COUNTDOWN) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            Location frozen = from.clone();
            frozen.setYaw(to.getYaw());
            frozen.setPitch(to.getPitch());
            event.setTo(frozen);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!inDuel(player) || player.hasPermission("radiantpvp.admin")) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (label.contains(":")) {
            label = label.substring(label.indexOf(':') + 1);
        }
        if (!label.equals("duel") && !label.equals("duelo")) {
            event.setCancelled(true);
            plugin.msg().send(player, "duel-command-blocked");
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        pendingRestore.remove(player.getUniqueId());
        for (Request request : new ArrayList<>(requests.values())) {
            if (request.everyone().contains(player.getUniqueId())) {
                requests.remove(request.id);
                request.timeout.cancel();
                notifyAll(request, "duel-cancelled");
            }
        }
        Duel duel = duels.get(player.getUniqueId());
        if (duel == null) {
            return;
        }
        if (duel.state != State.ENDING) {
            eliminate(duel, player, null, false);
        }
        PlayerSnapshot snapshot = duel.snapshots.remove(player.getUniqueId());
        if (snapshot != null && !player.isDead()) {
            giveBack(player, snapshot, true);
        }
        duels.remove(player.getUniqueId());
    }

    /** A copy on disk means the duel never gave the inventory back (crash, or they left while dead). */
    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    private void recover(Player player) {
        if (!recovery.exists(player.getUniqueId())) {
            return;
        }
        PlayerSnapshot snapshot = recovery.load(player.getUniqueId());
        if (snapshot == null) {
            return;
        }
        if (player.isDead()) {
            pendingRestore.put(player.getUniqueId(), snapshot);
            return;
        }
        giveBack(player, snapshot, true);
        plugin.getLogger().info("Inventario previo al duelo devuelto a " + player.getName() + ".");
    }
}
