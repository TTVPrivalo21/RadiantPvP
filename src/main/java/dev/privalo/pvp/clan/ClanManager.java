package dev.privalo.pvp.clan;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.stats.SqliteStorage;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.ItemCodec;
import dev.privalo.pvp.util.Locs;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Clans: membership, ranks, invitations and join requests, flags, alliances and rivalries, war stats, home,
 * shared chest, bank, upgrades, banner, chat and admin tools. Everything lives in memory and is written
 * asynchronously on the stats thread (same SQLite database or data/clans.yml).
 */
public final class ClanManager implements Listener {

    /** Ranking criteria for the clan top. */
    public enum Sort {
        ELO("ELO"), WINS("Victorias"), KILLS("Kills");

        private final String label;

        Sort(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public Sort next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public static Sort parse(String text) {
            if (text == null) {
                return ELO;
            }
            return switch (text.toLowerCase(Locale.ROOT)) {
                case "wins", "victorias", "duels", "duelos" -> WINS;
                case "kills" -> KILLS;
                default -> ELO;
            };
        }
    }

    /** Upgrades bought with the clan bank. */
    public enum Upgrade {
        SLOTS("slots"), CHEST("chest"), LEVEL("level");

        private final String key;

        Upgrade(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public static Upgrade parse(String text) {
            for (Upgrade upgrade : values()) {
                if (upgrade.key.equalsIgnoreCase(text) || upgrade.name().equalsIgnoreCase(text)) {
                    return upgrade;
                }
            }
            return null;
        }
    }

    /** A pending invitation. */
    public record Invite(UUID clanId, String inviter, long expiresAt) {
    }

    /** A pending join request. */
    public record JoinRequest(UUID player, String name, long expiresAt) {
    }

    private final RadiantPvP plugin;
    private final Messages messages = new Messages();
    private final ClanChests chests;
    private final ClanHomes homes;
    private final Map<UUID, Clan> clans = new LinkedHashMap<>();
    private final Map<UUID, Clan> byMember = new HashMap<>();
    private final Map<UUID, Map<UUID, Invite>> invites = new HashMap<>();
    private final Map<String, Long> inviteCooldowns = new HashMap<>();
    private final Map<UUID, Map<UUID, JoinRequest>> joinRequests = new HashMap<>();
    /** target clan → (requesting clan → expiry). */
    private final Map<UUID, Map<UUID, Long>> allyRequests = new HashMap<>();
    private final Set<UUID> chatMode = ConcurrentHashMap.newKeySet();
    private ClanStorage storage;
    private BukkitTask flushTask;

    public ClanManager(RadiantPvP plugin) {
        this.plugin = plugin;
        this.chests = new ClanChests(plugin);
        this.homes = new ClanHomes(plugin);
    }

    public YamlConfiguration config() {
        return plugin.clansConfig();
    }

    public Messages msg() {
        return messages;
    }

    public ClanChests chests() {
        return chests;
    }

    public ClanHomes homes() {
        return homes;
    }

    public boolean enabled() {
        return config().getBoolean("enabled", true);
    }

    // ── lifecycle ──

    public void start() {
        storage = plugin.stats().storage() instanceof SqliteStorage sqlite
                ? new SqliteClanStorage(sqlite.connection(), plugin.getLogger())
                : new YamlClanStorage(new File(plugin.getDataFolder(), "data/clans.yml"));
        try {
            List<Clan.Snapshot> loaded = plugin.stats().blocking(() -> {
                storage.open();
                return storage.loadAll();
            });
            Map<ClanFlag, Boolean> defaults = flagDefaults();
            for (Clan.Snapshot snapshot : loaded) {
                index(Clan.fromSnapshot(snapshot, defaults));
            }
            // relations pointing at clans that no longer exist are dropped
            for (Clan clan : clans.values()) {
                clan.allies().removeIf(id -> !clans.containsKey(id));
                clan.enemies().removeIf(id -> !clans.containsKey(id));
            }
            plugin.getLogger().info("Clanes: " + clans.size() + " cargados (" + storage.name() + ").");
        } catch (Exception ex) {
            plugin.getLogger().severe("No se pudieron cargar los clanes: " + ex.getMessage());
        }
        reload();
    }

    public void reload() {
        messages.load(config());
        if (flushTask != null) {
            flushTask.cancel();
        }
        long ticks = Math.max(200, Durations.ticks(plugin.getConfig().getString("storage.save-interval", "60s"), 1200));
        flushTask = Bukkit.getScheduler().runTaskTimer(plugin, this::flush, ticks, ticks);
    }

    /** flags.&lt;key&gt;.default from clans.yml for every flag. */
    public Map<ClanFlag, Boolean> flagDefaults() {
        Map<ClanFlag, Boolean> map = new EnumMap<>(ClanFlag.class);
        for (ClanFlag flag : ClanFlag.values()) {
            boolean fallback = flag == ClanFlag.FRIENDLY_FIRE
                    ? config().getBoolean("friendly-fire-default", false)
                    : flag == ClanFlag.JOIN_QUIT_ALERTS || flag == ClanFlag.MEMBERS_CLAN_HOME;
            map.put(flag, config().getBoolean("flags." + flag.key() + ".default", fallback));
        }
        return map;
    }

    private void index(Clan clan) {
        clans.put(clan.id(), clan);
        for (UUID member : clan.memberIds()) {
            byMember.put(member, clan);
        }
    }

    /** Writes changed clans (with fresh member ELO and open chests) on the storage thread. */
    public void flush() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            refreshMember(player);
        }
        chests.syncAll();
        List<Clan.Snapshot> pending = new ArrayList<>();
        for (Clan clan : clans.values()) {
            if (clan.dirty()) {
                pending.add(clan.snapshot());
                clan.clean();
            }
        }
        if (pending.isEmpty() || storage == null) {
            return;
        }
        plugin.stats().async(() -> {
            try {
                storage.save(pending);
            } catch (Exception ex) {
                plugin.getLogger().warning("No se pudieron guardar los clanes: " + ex.getMessage());
            }
        });
    }

    /** Queues the final save; must run before the stats thread shuts down. */
    public void shutdown() {
        if (flushTask != null) {
            flushTask.cancel();
            flushTask = null;
        }
        homes.shutdown();
        chests.shutdown();
        flush();
        chatMode.clear();
        invites.clear();
        joinRequests.clear();
        allyRequests.clear();
    }

    private void saveNow(Clan clan) {
        if (storage == null) {
            return;
        }
        chests.sync(clan);
        clan.clean();
        Clan.Snapshot snapshot = clan.snapshot();
        plugin.stats().async(() -> {
            try {
                storage.save(List.of(snapshot));
            } catch (Exception ex) {
                plugin.getLogger().warning("No se pudo guardar el clan " + snapshot.name() + ": " + ex.getMessage());
            }
        });
    }

    private void refreshMember(Player player) {
        Clan clan = byMember.get(player.getUniqueId());
        PlayerStats stats = plugin.stats().cached(player.getUniqueId());
        if (clan != null && stats != null) {
            clan.refresh(player.getUniqueId(), player.getName(), stats.elo());
        }
    }

    // ── queries ──

    public Clan clanOf(UUID uuid) {
        return byMember.get(uuid);
    }

    public Clan clan(UUID id) {
        return id == null ? null : clans.get(id);
    }

    public Clan byName(String name) {
        for (Clan clan : clans.values()) {
            if (clan.name().equalsIgnoreCase(name) || clan.tag().equalsIgnoreCase(name)) {
                return clan;
            }
        }
        return null;
    }

    public Collection<Clan> all() {
        return clans.values();
    }

    public String roleName(ClanRole role) {
        return config().getString("roles." + role.name(), role.name());
    }

    private ClanRole roleSetting(String path, ClanRole fallback) {
        String value = config().getString(path);
        return value == null ? fallback : ClanRole.parse(value);
    }

    /** Member slots: base max-members + bought slot levels, never above 28 (one GUI page). */
    public int maxMembers(Clan clan) {
        int base = config().getInt("max-members", 8);
        int perLevel = config().getInt("upgrades.slots.per-level", 4);
        return Math.max(2, Math.min(28, base + clan.slotsLevel() * perLevel));
    }

    /** Average ELO, using live stats for online members. */
    public int elo(Clan clan) {
        if (clan.size() == 0) {
            return 0;
        }
        long total = 0;
        for (Clan.Member member : clan.members()) {
            PlayerStats stats = plugin.stats().cached(member.uuid());
            total += stats != null ? stats.elo() : member.elo();
        }
        return (int) Math.round(total / (double) clan.size());
    }

    public List<Clan> top(Sort sort, int limit) {
        List<Clan> list = new ArrayList<>(clans.values());
        Map<UUID, Integer> elo = new HashMap<>();
        for (Clan clan : list) {
            elo.put(clan.id(), elo(clan));
        }
        Comparator<Clan> comparator = switch (sort) {
            case WINS -> Comparator.comparingInt(Clan::duelWins);
            case KILLS -> Comparator.comparingInt(Clan::kills);
            default -> Comparator.comparingInt(c -> elo.get(c.id()));
        };
        list.sort(comparator.reversed().thenComparing(c -> c.name().toLowerCase(Locale.ROOT)));
        return list.size() > limit ? new ArrayList<>(list.subList(0, limit)) : list;
    }

    /** Position in the ELO ranking (1 = best). */
    public int rank(Clan clan) {
        return top(Sort.ELO, Integer.MAX_VALUE).indexOf(clan) + 1;
    }

    public String sortValue(Clan clan, Sort sort) {
        return switch (sort) {
            case WINS -> String.valueOf(clan.duelWins());
            case KILLS -> String.valueOf(clan.kills());
            default -> String.valueOf(elo(clan));
        };
    }

    public boolean allied(Clan a, Clan b) {
        return a != null && b != null && a != b && a.allies().contains(b.id()) && b.allies().contains(a.id());
    }

    /** At war when either side declared the other an enemy. */
    public boolean atWar(Clan a, Clan b) {
        return a != null && b != null && a != b && (a.enemies().contains(b.id()) || b.enemies().contains(a.id()));
    }

    /** True when the damage must be cancelled: same clan without friendly fire, or allies without ally fire. */
    public boolean protects(Player attacker, Player victim) {
        if (!enabled() || attacker.equals(victim)) {
            return false;
        }
        Clan a = byMember.get(attacker.getUniqueId());
        Clan b = byMember.get(victim.getUniqueId());
        if (a == null || b == null) {
            return false;
        }
        if (a == b) {
            return !a.friendlyFire();
        }
        return allied(a, b) && !(a.flag(ClanFlag.ALLY_FIRE) && b.flag(ClanFlag.ALLY_FIRE));
    }

    /** Active (non-expired) invitations of a player. */
    public List<Invite> invitesOf(UUID player) {
        Map<UUID, Invite> map = invites.get(player);
        if (map == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        map.values().removeIf(invite -> invite.expiresAt() <= now || !clans.containsKey(invite.clanId()));
        if (map.isEmpty()) {
            invites.remove(player);
            return List.of();
        }
        return new ArrayList<>(map.values());
    }

    /** Active join requests to a clan. */
    public List<JoinRequest> requestsOf(Clan clan) {
        Map<UUID, JoinRequest> map = joinRequests.get(clan.id());
        if (map == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        map.values().removeIf(request -> request.expiresAt() <= now || byMember.containsKey(request.player()));
        return new ArrayList<>(map.values());
    }

    /** Clans that asked this clan for an alliance (not expired). */
    public List<Clan> allyRequestsTo(Clan clan) {
        Map<UUID, Long> map = allyRequests.get(clan.id());
        if (map == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        map.entrySet().removeIf(entry -> entry.getValue() <= now || !clans.containsKey(entry.getKey()));
        List<Clan> list = new ArrayList<>();
        for (UUID id : map.keySet()) {
            list.add(clans.get(id));
        }
        return list;
    }

    public List<Clan> resolve(Collection<UUID> ids) {
        List<Clan> list = new ArrayList<>();
        for (UUID id : ids) {
            Clan clan = clans.get(id);
            if (clan != null) {
                list.add(clan);
            }
        }
        return list;
    }

    public String format(double amount) {
        return plugin.currency().format(amount);
    }

    /** Placeholders shared by messages and GUI items. */
    public String[] placeholders(Clan clan, Player viewer) {
        Clan.Member leader = clan.leader();
        Clan.Member self = viewer == null ? null : clan.member(viewer.getUniqueId());
        return new String[]{"clan", clan.name(), "tag", clan.tag(), "members", String.valueOf(clan.size()),
                "max", String.valueOf(maxMembers(clan)), "leader", leader == null ? "-" : leader.name(),
                "elo", String.valueOf(elo(clan)), "kills", String.valueOf(clan.kills()), "deaths", String.valueOf(clan.deaths()),
                "kdr", String.format(Locale.ROOT, "%.2f", clan.kdr()), "wins", String.valueOf(clan.duelWins()),
                "ff", word(clan.friendlyFire()), "role", self == null ? "-" : roleName(self.role()),
                "bank", format(clan.bank()), "level", String.valueOf(clan.level()),
                "allies", String.valueOf(clan.allies().size()), "enemies", String.valueOf(clan.enemies().size()),
                "war_kills", String.valueOf(clan.warKills()), "war_points", String.valueOf(clan.warPoints()),
                "chest_slots", String.valueOf(chests.rows(clan) * 9), "home", word(!clan.home().isEmpty())};
    }

    public String word(boolean value) {
        return messages.raw(value ? "word-yes" : "word-no");
    }

    private void broadcast(Clan clan, String key, String... kv) {
        for (UUID uuid : clan.memberIds()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                messages.send(player, key, kv);
            }
        }
    }

    private void notifyOfficers(Clan clan, String key, String... kv) {
        for (Clan.Member member : clan.members()) {
            Player player = Bukkit.getPlayer(member.uuid());
            if (player != null && member.role().atLeast(ClanRole.OFFICER)) {
                messages.send(player, key, kv);
            }
        }
    }

    private boolean checkEnabled(CommandSender sender) {
        if (!enabled()) {
            messages.send(sender, "disabled");
            return false;
        }
        return true;
    }

    private Clan requireClan(Player player) {
        Clan clan = byMember.get(player.getUniqueId());
        if (clan == null) {
            messages.send(player, "no-clan");
        }
        return clan;
    }

    public boolean hasRole(Player player, Clan clan, ClanRole role) {
        Clan.Member member = clan.member(player.getUniqueId());
        return member != null && member.role().atLeast(role);
    }

    private boolean requireRole(Player player, Clan clan, ClanRole role) {
        if (!hasRole(player, clan, role)) {
            messages.send(player, "no-rank");
            return false;
        }
        return true;
    }

    private boolean validText(String text, String path) {
        int min = config().getInt(path + ".min-length", 3);
        int max = config().getInt(path + ".max-length", 16);
        String pattern = config().getString("allowed-pattern", "[A-Za-z0-9_]+");
        return text.length() >= min && text.length() <= max && text.matches(pattern);
    }

    // ── membership ──

    public boolean create(Player player, String name, String tag) {
        if (!checkEnabled(player)) {
            return false;
        }
        if (byMember.containsKey(player.getUniqueId())) {
            messages.send(player, "already-in-clan");
            return false;
        }
        if (!validText(name, "name")) {
            messages.send(player, "invalid-name", "min", String.valueOf(config().getInt("name.min-length", 3)),
                    "max", String.valueOf(config().getInt("name.max-length", 16)));
            return false;
        }
        if (!validText(tag, "tag")) {
            messages.send(player, "invalid-tag", "min", String.valueOf(config().getInt("tag.min-length", 2)),
                    "max", String.valueOf(config().getInt("tag.max-length", 5)));
            return false;
        }
        for (Clan clan : clans.values()) {
            if (clan.name().equalsIgnoreCase(name) || clan.tag().equalsIgnoreCase(tag)
                    || clan.name().equalsIgnoreCase(tag) || clan.tag().equalsIgnoreCase(name)) {
                messages.send(player, "name-taken");
                return false;
            }
        }
        Clan clan = new Clan(UUID.randomUUID(), name, tag, System.currentTimeMillis(), flagDefaults());
        clan.add(player.getUniqueId(), player.getName(), ClanRole.LEADER, plugin.stats().get(player).elo());
        index(clan);
        invites.remove(player.getUniqueId());
        forgetJoinRequests(player.getUniqueId());
        saveNow(clan);
        messages.send(player, "created", "clan", name, "tag", tag);
        messages.broadcast("created-broadcast", "player", player.getName(), "clan", name, "tag", tag);
        return true;
    }

    private void join(Clan clan, UUID uuid, String name) {
        PlayerStats stats = plugin.stats().cached(uuid);
        clan.add(uuid, name, ClanRole.MEMBER, stats == null ? plugin.getConfig().getInt("elo.start", 1000) : stats.elo());
        byMember.put(uuid, clan);
        invites.remove(uuid);
        forgetJoinRequests(uuid);
        saveNow(clan);
        broadcast(clan, "joined", "player", name);
    }

    private void forgetJoinRequests(UUID player) {
        for (Map<UUID, JoinRequest> map : joinRequests.values()) {
            map.remove(player);
        }
    }

    public boolean invite(Player player, Player target) {
        if (!checkEnabled(player)) {
            return false;
        }
        Clan clan = requireClan(player);
        if (clan == null || !requireRole(player, clan, ClanRole.OFFICER)) {
            return false;
        }
        if (target.equals(player)) {
            messages.send(player, "invite-self");
            return false;
        }
        if (byMember.containsKey(target.getUniqueId())) {
            messages.send(player, "target-in-clan", "player", target.getName());
            return false;
        }
        if (clan.size() >= maxMembers(clan)) {
            messages.send(player, "clan-full", "max", String.valueOf(maxMembers(clan)));
            return false;
        }
        long now = System.currentTimeMillis();
        String key = clan.id() + ">" + target.getUniqueId();
        long cooldown = Durations.millis(config().getString("invite-cooldown", "30s"), 30_000);
        Long last = inviteCooldowns.get(key);
        if (last != null && now - last < cooldown) {
            messages.send(player, "invite-cooldown", "time", Text.time((cooldown - (now - last) + 999) / 1000));
            return false;
        }
        inviteCooldowns.put(key, now);
        if (inviteCooldowns.size() > 1000) {
            inviteCooldowns.values().removeIf(time -> now - time > cooldown);
        }
        long expire = Durations.millis(config().getString("invite-expire", "5m"), 300_000);
        invites.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>())
                .put(clan.id(), new Invite(clan.id(), player.getName(), now + expire));
        messages.send(player, "invite-sent", "player", target.getName());
        messages.send(target, "invite-received", "player", player.getName(), "clan", clan.name(), "tag", clan.tag(),
                "time", Text.time(expire / 1000));
        Fx.sound(target, "block.note_block.pling:1:1.2");
        return true;
    }

    /** Accepts the invitation of a clan (null = the most recent one). */
    public boolean accept(Player player, String clanName) {
        if (!checkEnabled(player)) {
            return false;
        }
        if (byMember.containsKey(player.getUniqueId())) {
            messages.send(player, "already-in-clan");
            return false;
        }
        Invite invite = findInvite(player, clanName);
        if (invite == null) {
            return false;
        }
        Clan clan = clans.get(invite.clanId());
        if (clan.size() >= maxMembers(clan)) {
            messages.send(player, "clan-full", "max", String.valueOf(maxMembers(clan)));
            return false;
        }
        join(clan, player.getUniqueId(), player.getName());
        return true;
    }

    public boolean deny(Player player, String clanName) {
        Invite invite = findInvite(player, clanName);
        if (invite == null) {
            return false;
        }
        Map<UUID, Invite> map = invites.get(player.getUniqueId());
        if (map != null) {
            map.remove(invite.clanId());
        }
        Clan clan = clans.get(invite.clanId());
        messages.send(player, "invite-denied", "clan", clan.name());
        notifyOfficers(clan, "invite-denied-notify", "player", player.getName());
        return true;
    }

    private Invite findInvite(Player player, String clanName) {
        List<Invite> list = invitesOf(player.getUniqueId());
        if (list.isEmpty()) {
            messages.send(player, "no-invites");
            return null;
        }
        if (clanName == null) {
            return list.get(list.size() - 1);
        }
        Clan clan = byName(clanName);
        for (Invite invite : list) {
            if (clan != null && invite.clanId().equals(clan.id())) {
                return invite;
            }
        }
        messages.send(player, "no-invite");
        return null;
    }

    /** /clan join: joins directly with the open-join flag, otherwise sends a request to the officers. */
    public boolean requestJoin(Player player, String clanName) {
        if (!checkEnabled(player)) {
            return false;
        }
        if (byMember.containsKey(player.getUniqueId())) {
            messages.send(player, "already-in-clan");
            return false;
        }
        Clan clan = byName(clanName);
        if (clan == null) {
            messages.send(player, "unknown-clan", "clan", Text.escape(clanName));
            return false;
        }
        if (clan.size() >= maxMembers(clan)) {
            messages.send(player, "clan-full", "max", String.valueOf(maxMembers(clan)));
            return false;
        }
        if (clan.flag(ClanFlag.OPEN_JOIN)) {
            join(clan, player.getUniqueId(), player.getName());
            return true;
        }
        Map<UUID, JoinRequest> map = joinRequests.computeIfAbsent(clan.id(), k -> new LinkedHashMap<>());
        if (map.containsKey(player.getUniqueId()) && map.get(player.getUniqueId()).expiresAt() > System.currentTimeMillis()) {
            messages.send(player, "join-already-requested", "clan", clan.name());
            return false;
        }
        long expire = Durations.millis(config().getString("invite-expire", "5m"), 300_000);
        map.put(player.getUniqueId(), new JoinRequest(player.getUniqueId(), player.getName(), System.currentTimeMillis() + expire));
        messages.send(player, "join-requested", "clan", clan.name());
        notifyOfficers(clan, "join-request-received", "player", player.getName());
        return true;
    }

    public boolean acceptRequest(Player actor, UUID requester) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.OFFICER)) {
            return false;
        }
        JoinRequest request = null;
        for (JoinRequest candidate : requestsOf(clan)) {
            if (candidate.player().equals(requester)) {
                request = candidate;
            }
        }
        if (request == null) {
            messages.send(actor, "no-request");
            return false;
        }
        if (clan.size() >= maxMembers(clan)) {
            messages.send(actor, "clan-full", "max", String.valueOf(maxMembers(clan)));
            return false;
        }
        join(clan, request.player(), request.name());
        return true;
    }

    public boolean denyRequest(Player actor, UUID requester) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.OFFICER)) {
            return false;
        }
        Map<UUID, JoinRequest> map = joinRequests.get(clan.id());
        JoinRequest request = map == null ? null : map.remove(requester);
        if (request == null) {
            messages.send(actor, "no-request");
            return false;
        }
        messages.send(actor, "request-denied", "player", request.name());
        Player target = Bukkit.getPlayer(requester);
        if (target != null) {
            messages.send(target, "request-denied-notify", "clan", clan.name());
        }
        return true;
    }

    /** Removes a member and closes their clan views. */
    private void removeMember(Clan clan, UUID uuid) {
        clan.remove(uuid);
        byMember.remove(uuid);
        chatMode.remove(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            plugin.menus().closeFor(player);
            chests.closeFor(player);
            homes.cancel(player, null);
        }
    }

    /** Kicks a member by UUID (officers kick members, the leader kicks anyone). */
    public boolean kick(Player actor, UUID target) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.OFFICER)) {
            return false;
        }
        Clan.Member member = clan.member(target);
        if (member == null || target.equals(actor.getUniqueId())) {
            messages.send(actor, "not-member", "player", member == null ? "?" : member.name());
            return false;
        }
        if (member.role().weight() >= clan.member(actor.getUniqueId()).role().weight()) {
            messages.send(actor, "no-rank");
            return false;
        }
        broadcast(clan, "kicked", "player", member.name(), "actor", actor.getName());
        removeMember(clan, target);
        saveNow(clan);
        Player kicked = Bukkit.getPlayer(target);
        if (kicked != null) {
            messages.send(kicked, "kicked-self", "clan", clan.name());
        }
        return true;
    }

    public boolean leave(Player player) {
        Clan clan = requireClan(player);
        if (clan == null) {
            return false;
        }
        if (clan.member(player.getUniqueId()).role() == ClanRole.LEADER) {
            if (clan.size() > 1) {
                messages.send(player, "leader-cannot-leave");
                return false;
            }
            return disband(player);
        }
        removeMember(clan, player.getUniqueId());
        saveNow(clan);
        messages.send(player, "left-self", "clan", clan.name());
        broadcast(clan, "left", "player", player.getName());
        return true;
    }

    public boolean promote(Player actor, UUID target) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.LEADER)) {
            return false;
        }
        Clan.Member member = clan.member(target);
        if (member == null) {
            messages.send(actor, "not-member", "player", "?");
            return false;
        }
        if (member.role() != ClanRole.MEMBER) {
            messages.send(actor, "cannot-promote");
            return false;
        }
        clan.role(target, ClanRole.OFFICER);
        saveNow(clan);
        broadcast(clan, "promoted", "player", member.name(), "role", roleName(ClanRole.OFFICER));
        return true;
    }

    public boolean demote(Player actor, UUID target) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.LEADER)) {
            return false;
        }
        Clan.Member member = clan.member(target);
        if (member == null) {
            messages.send(actor, "not-member", "player", "?");
            return false;
        }
        if (member.role() != ClanRole.OFFICER) {
            messages.send(actor, "cannot-demote");
            return false;
        }
        clan.role(target, ClanRole.MEMBER);
        saveNow(clan);
        broadcast(clan, "demoted", "player", member.name(), "role", roleName(ClanRole.MEMBER));
        return true;
    }

    public boolean transferLeader(Player actor, UUID target) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.LEADER)) {
            return false;
        }
        Clan.Member member = clan.member(target);
        if (member == null || target.equals(actor.getUniqueId())) {
            messages.send(actor, "not-member", "player", member == null ? "?" : member.name());
            return false;
        }
        clan.role(actor.getUniqueId(), ClanRole.OFFICER);
        clan.role(target, ClanRole.LEADER);
        saveNow(clan);
        broadcast(clan, "new-leader", "player", member.name());
        return true;
    }

    public boolean disband(Player actor) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.LEADER)) {
            return false;
        }
        removeClan(clan);
        return true;
    }

    /** Deletes a clan everywhere: members, relations, requests, chest and storage. */
    private void removeClan(Clan clan) {
        broadcast(clan, "disbanded", "clan", clan.name());
        for (UUID uuid : new ArrayList<>(clan.memberIds())) {
            byMember.remove(uuid);
            chatMode.remove(uuid);
            Player member = Bukkit.getPlayer(uuid);
            if (member != null) {
                plugin.menus().closeFor(member);
                homes.cancel(member, null);
            }
        }
        chests.discard(clan.id());
        clans.remove(clan.id());
        UUID id = clan.id();
        for (Clan other : clans.values()) {
            other.ally(id, false);
            other.enemy(id, false);
        }
        for (Map<UUID, Invite> map : invites.values()) {
            map.remove(id);
        }
        joinRequests.remove(id);
        allyRequests.remove(id);
        for (Map<UUID, Long> map : allyRequests.values()) {
            map.remove(id);
        }
        plugin.stats().async(() -> {
            try {
                storage.delete(id);
            } catch (Exception ex) {
                plugin.getLogger().warning("No se pudo borrar el clan " + id + ": " + ex.getMessage());
            }
        });
    }

    // ── flags ──

    /** Minimum rank to change a flag (flags.&lt;key&gt;.min-role, OFFICER by default). */
    public ClanRole flagRole(ClanFlag flag) {
        return roleSetting("flags." + flag.key() + ".min-role", ClanRole.OFFICER);
    }

    public boolean toggleFlag(Player actor, ClanFlag flag) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, flagRole(flag))) {
            return false;
        }
        setFlag(clan, flag, !clan.flag(flag), actor.getName());
        return true;
    }

    /** Sets a flag (players through {@link #toggleFlag}, admins directly) and tells the clan. */
    public void setFlag(Clan clan, ClanFlag flag, boolean value, String actor) {
        clan.flag(flag, value);
        saveNow(clan);
        broadcast(clan, "flag-changed", "player", actor, "flag", flagName(flag), "state", word(value));
    }

    public String flagName(ClanFlag flag) {
        return config().getString("flags." + flag.key() + ".name", flag.key());
    }

    // ── relations ──

    private boolean checkRelationTarget(Player actor, Clan own, Clan target) {
        if (target == null) {
            return false;
        }
        if (own == target) {
            messages.send(actor, "relation-self");
            return false;
        }
        return requireRole(actor, own, roleSetting("relations.min-role", ClanRole.OFFICER));
    }

    /** Asks for an alliance; when the other clan already asked us, the alliance is formed. */
    public boolean ally(Player actor, Clan target) {
        Clan own = requireClan(actor);
        if (own == null || !checkRelationTarget(actor, own, target)) {
            return false;
        }
        if (allied(own, target)) {
            messages.send(actor, "ally-already", "clan", target.name());
            return false;
        }
        int max = config().getInt("relations.max-allies", 3);
        if (own.allies().size() >= max || target.allies().size() >= max) {
            messages.send(actor, "ally-max", "max", String.valueOf(max));
            return false;
        }
        Map<UUID, Long> incoming = allyRequests.get(own.id());
        if (incoming != null && incoming.remove(target.id()) != null) {
            own.enemy(target.id(), false);
            target.enemy(own.id(), false);
            own.ally(target.id(), true);
            target.ally(own.id(), true);
            saveNow(own);
            saveNow(target);
            broadcast(own, "ally-formed", "clan", target.name());
            broadcast(target, "ally-formed", "clan", own.name());
            return true;
        }
        long expire = Durations.millis(config().getString("relations.request-expire", "5m"), 300_000);
        allyRequests.computeIfAbsent(target.id(), k -> new LinkedHashMap<>()).put(own.id(), System.currentTimeMillis() + expire);
        broadcast(own, "ally-requested", "clan", target.name(), "player", actor.getName());
        notifyOfficers(target, "ally-request-received", "clan", own.name(), "time", Text.time(expire / 1000));
        return true;
    }

    public boolean unally(Player actor, Clan target) {
        Clan own = requireClan(actor);
        if (own == null || !checkRelationTarget(actor, own, target)) {
            return false;
        }
        if (!own.allies().contains(target.id())) {
            messages.send(actor, "ally-not", "clan", target.name());
            return false;
        }
        breakAlliance(own, target);
        return true;
    }

    private void breakAlliance(Clan a, Clan b) {
        a.ally(b.id(), false);
        b.ally(a.id(), false);
        saveNow(a);
        saveNow(b);
        broadcast(a, "ally-removed", "clan", b.name());
        broadcast(b, "ally-removed", "clan", a.name());
    }

    public boolean enemy(Player actor, Clan target) {
        Clan own = requireClan(actor);
        if (own == null || !checkRelationTarget(actor, own, target)) {
            return false;
        }
        if (own.enemies().contains(target.id())) {
            messages.send(actor, "enemy-already", "clan", target.name());
            return false;
        }
        if (own.allies().contains(target.id())) {
            breakAlliance(own, target);
        }
        own.enemy(target.id(), true);
        saveNow(own);
        broadcast(own, "enemy-declared", "clan", target.name(), "player", actor.getName());
        broadcast(target, "enemy-declared-notify", "clan", own.name());
        return true;
    }

    public boolean unenemy(Player actor, Clan target) {
        Clan own = requireClan(actor);
        if (own == null || !checkRelationTarget(actor, own, target)) {
            return false;
        }
        if (!own.enemies().contains(target.id())) {
            messages.send(actor, "enemy-not", "clan", target.name());
            return false;
        }
        own.enemy(target.id(), false);
        saveNow(own);
        broadcast(own, "enemy-removed", "clan", target.name());
        broadcast(target, "enemy-removed-notify", "clan", own.name());
        return true;
    }

    // ── home ──

    public boolean setHome(Player actor) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, roleSetting("home.set-role", ClanRole.OFFICER))) {
            return false;
        }
        clan.home(Locs.serialize(actor.getLocation()));
        saveNow(clan);
        broadcast(clan, "home-set", "player", actor.getName(), "location", Locs.pretty(actor.getLocation()));
        return true;
    }

    public boolean home(Player player) {
        Clan clan = requireClan(player);
        if (clan == null) {
            return false;
        }
        if (!clan.flag(ClanFlag.MEMBERS_CLAN_HOME) && !hasRole(player, clan, ClanRole.OFFICER)) {
            messages.send(player, "home-no-access");
            return false;
        }
        if (clan.home().isEmpty()) {
            messages.send(player, "home-not-set");
            return false;
        }
        Location destination = Locs.parse(clan.home());
        if (destination == null) {
            messages.send(player, "home-world-missing");
            return false;
        }
        if (plugin.combat().isTagged(player) || plugin.duels().inDuel(player)) {
            messages.send(player, "home-in-combat");
            return false;
        }
        homes.start(player, destination);
        return true;
    }

    // ── chest ──

    public boolean canUseChest(Player player, Clan clan) {
        Clan.Member member = clan.member(player.getUniqueId());
        if (member == null) {
            return false;
        }
        return !clan.flag(ClanFlag.OFFICERS_ONLY_CHEST) || member.role().atLeast(ClanRole.OFFICER);
    }

    public boolean openChest(Player player) {
        Clan clan = requireClan(player);
        if (clan == null) {
            return false;
        }
        if (!canUseChest(player, clan)) {
            messages.send(player, "chest-no-access");
            return false;
        }
        chests.open(player, clan);
        return true;
    }

    // ── bank ──

    public boolean deposit(Player player, double amount) {
        Clan clan = requireClan(player);
        if (clan == null) {
            return false;
        }
        if (amount <= 0 || Double.isNaN(amount) || Double.isInfinite(amount)) {
            messages.send(player, "invalid-amount");
            return false;
        }
        if (!plugin.currency().take(player, amount)) {
            messages.send(player, "bank-no-money", "amount", format(amount));
            return false;
        }
        clan.bank(clan.bank() + amount);
        saveNow(clan);
        broadcast(clan, "bank-deposit", "player", player.getName(), "amount", format(amount), "bank", format(clan.bank()));
        return true;
    }

    public boolean withdraw(Player player, double amount) {
        Clan clan = requireClan(player);
        if (clan == null || !requireRole(player, clan, roleSetting("bank.withdraw-role", ClanRole.OFFICER))) {
            return false;
        }
        if (amount <= 0 || Double.isNaN(amount) || Double.isInfinite(amount)) {
            messages.send(player, "invalid-amount");
            return false;
        }
        if (clan.bank() < amount) {
            messages.send(player, "bank-no-funds", "bank", format(clan.bank()));
            return false;
        }
        clan.bank(clan.bank() - amount);
        plugin.currency().give(player.getUniqueId(), player.getName(), amount);
        saveNow(clan);
        broadcast(clan, "bank-withdraw", "player", player.getName(), "amount", format(amount), "bank", format(clan.bank()));
        return true;
    }

    // ── upgrades ──

    public int upgradeLevel(Clan clan, Upgrade upgrade) {
        return switch (upgrade) {
            case SLOTS -> clan.slotsLevel();
            case CHEST -> clan.chestLevel();
            case LEVEL -> clan.level() - 1;
        };
    }

    public int upgradeMax(Upgrade upgrade) {
        int max = config().getDoubleList("upgrades." + upgrade.key() + ".costs").size();
        if (upgrade == Upgrade.CHEST) {
            max = Math.min(max, 6 - Math.max(1, Math.min(6, config().getInt("upgrades.chest.base-rows", 1))));
        }
        if (upgrade == Upgrade.SLOTS) {
            int base = config().getInt("max-members", 8);
            int perLevel = Math.max(1, config().getInt("upgrades.slots.per-level", 4));
            max = Math.min(max, Math.max(0, (28 - base + perLevel - 1) / perLevel));
        }
        return Math.max(0, max);
    }

    /** Cost of the next level, or -1 when maxed. */
    public double upgradeCost(Clan clan, Upgrade upgrade) {
        int level = upgradeLevel(clan, upgrade);
        List<Double> costs = config().getDoubleList("upgrades." + upgrade.key() + ".costs");
        return level >= upgradeMax(upgrade) || level >= costs.size() ? -1 : costs.get(level);
    }

    public String upgradeName(Upgrade upgrade) {
        return config().getString("upgrades." + upgrade.key() + ".name", upgrade.key());
    }

    public boolean upgrade(Player actor, Upgrade upgrade) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, roleSetting("upgrades.min-role", ClanRole.OFFICER))) {
            return false;
        }
        double cost = upgradeCost(clan, upgrade);
        if (cost < 0) {
            messages.send(actor, "upgrade-maxed", "upgrade", upgradeName(upgrade));
            return false;
        }
        if (clan.bank() < cost) {
            messages.send(actor, "upgrade-no-funds", "upgrade", upgradeName(upgrade), "cost", format(cost), "bank", format(clan.bank()));
            return false;
        }
        clan.bank(clan.bank() - cost);
        applyUpgradeLevel(clan, upgrade, upgradeLevel(clan, upgrade) + 1);
        saveNow(clan);
        broadcast(clan, "upgrade-done", "player", actor.getName(), "upgrade", upgradeName(upgrade),
                "level", String.valueOf(upgradeLevel(clan, upgrade)), "cost", format(cost));
        Fx.sound(actor, "ui.toast.challenge_complete:0.7:1.3");
        return true;
    }

    private void applyUpgradeLevel(Clan clan, Upgrade upgrade, int level) {
        switch (upgrade) {
            case SLOTS -> clan.slotsLevel(level);
            case CHEST -> {
                chests.sync(clan);
                clan.chestLevel(level);
                chests.resize(clan);
            }
            case LEVEL -> clan.level(level + 1);
        }
    }

    // ── banner ──

    public boolean setBanner(Player actor) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.OFFICER)) {
            return false;
        }
        ItemStack hand = actor.getInventory().getItemInMainHand();
        if (hand.getType().isAir() || !hand.getType().name().endsWith("_BANNER")) {
            messages.send(actor, "banner-not-holding");
            return false;
        }
        ItemStack copy = hand.clone();
        copy.setAmount(1);
        clan.banner(ItemCodec.encode(copy));
        saveNow(clan);
        broadcast(clan, "banner-set", "player", actor.getName());
        return true;
    }

    public boolean getBanner(Player player) {
        Clan clan = requireClan(player);
        if (clan == null) {
            return false;
        }
        ItemStack banner = bannerItem(clan);
        if (banner == null) {
            messages.send(player, "banner-none");
            return false;
        }
        for (ItemStack rest : player.getInventory().addItem(banner).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
        messages.send(player, "banner-given");
        return true;
    }

    /** A copy of the clan banner, or null. */
    public ItemStack bannerItem(Clan clan) {
        return ItemCodec.decode(clan.banner(), plugin.getLogger());
    }

    // ── chat ──

    /** Toggles chat mode; returns the new state (false when the player has no clan). */
    public boolean toggleChat(Player player) {
        if (requireClan(player) == null) {
            return false;
        }
        if (chatMode.remove(player.getUniqueId())) {
            messages.send(player, "chat-off");
            return false;
        }
        chatMode.add(player.getUniqueId());
        messages.send(player, "chat-on");
        return true;
    }

    /** Sends a message to the player's clan (main thread). */
    public void chat(Player player, String message) {
        Clan clan = requireClan(player);
        if (clan == null) {
            return;
        }
        Clan.Member member = clan.member(player.getUniqueId());
        String line = Messages.apply(config().getString("chat-format", "%player%: %message%"), "tag", clan.tag(),
                "role", roleName(member.role()), "player", player.getName(), "message", Text.escape(message));
        for (UUID uuid : clan.memberIds()) {
            Player target = Bukkit.getPlayer(uuid);
            if (target != null) {
                target.sendMessage(Text.parse(line));
            }
        }
        Bukkit.getConsoleSender().sendMessage(Text.parse(line));
    }

    public void sendInfo(CommandSender sender, Clan clan) {
        List<String> names = new ArrayList<>();
        for (Clan.Member member : clan.members()) {
            boolean online = Bukkit.getPlayer(member.uuid()) != null;
            names.add((online ? "<#F87171>" : "<gray>") + member.name() + " <dark_gray>(" + roleName(member.role()) + ")</dark_gray>");
        }
        List<String> allies = new ArrayList<>();
        for (Clan ally : resolve(clan.allies())) {
            allies.add(ally.name());
        }
        List<String> enemies = new ArrayList<>();
        for (Clan enemy : resolve(clan.enemies())) {
            enemies.add(enemy.name());
        }
        String[] base = placeholders(clan, sender instanceof Player p ? p : null);
        String[] kv = new String[base.length + 6];
        System.arraycopy(base, 0, kv, 0, base.length);
        kv[base.length] = "list";
        kv[base.length + 1] = String.join("<gray>, </gray>", names);
        kv[base.length + 2] = "ally_list";
        kv[base.length + 3] = allies.isEmpty() ? "-" : String.join(", ", allies);
        kv[base.length + 4] = "enemy_list";
        kv[base.length + 5] = enemies.isEmpty() ? "-" : String.join(", ", enemies);
        messages.sendPlain(sender, "info", kv);
    }

    /** Clan ranking in chat (/clan top, /pvp top clans). */
    public void sendTop(CommandSender sender, Sort sort) {
        List<Clan> top = top(sort, 10);
        if (top.isEmpty()) {
            messages.send(sender, "top-empty");
            return;
        }
        messages.sendPlain(sender, "top-header", "sort", sort.label());
        int rank = 1;
        for (Clan clan : top) {
            messages.sendPlain(sender, "top-line", "rank", String.valueOf(rank++), "clan", clan.name(), "tag", clan.tag(),
                    "value", sortValue(clan, sort));
        }
    }

    // ── stats integration ──

    /**
     * PvP kill: the killer's clan gets a kill and the victim's a death (same clan ignored). Between clans at war
     * the killer's clan earns war points and the killer personal points.
     */
    public void recordKill(UUID killer, UUID victim) {
        Clan killerClan = byMember.get(killer);
        Clan victimClan = byMember.get(victim);
        if (killerClan != null && killerClan == victimClan) {
            return;
        }
        if (killerClan != null) {
            killerClan.addKill();
        }
        if (victimClan != null) {
            victimClan.addDeath();
        }
        if (atWar(killerClan, victimClan)) {
            int clanPoints = config().getInt("war.clan-points-per-kill", 10);
            double playerPoints = config().getDouble("war.player-points-per-kill", 5);
            killerClan.addWarKill(clanPoints);
            Player player = Bukkit.getPlayer(killer);
            if (player != null) {
                if (playerPoints > 0) {
                    plugin.stats().get(player).addPoints(playerPoints);
                }
                messages.send(player, "war-kill", "clan", victimClan.name(), "points", String.valueOf(clanPoints),
                        "player_points", Text.number(playerPoints));
            }
        }
    }

    /** Duel winners: each distinct clan among them gets one win. */
    public void recordDuelWin(Collection<UUID> winners) {
        Set<Clan> credited = new HashSet<>();
        for (UUID uuid : winners) {
            Clan clan = byMember.get(uuid);
            if (clan != null && credited.add(clan)) {
                clan.addDuelWin();
            }
        }
    }

    // ── admin ──

    public void adminDisband(CommandSender sender, Clan clan) {
        String name = clan.name();
        removeClan(clan);
        messages.send(sender, "admin-disbanded", "clan", name);
    }

    public void adminSetLeader(CommandSender sender, Clan clan, Clan.Member member) {
        Clan.Member old = clan.leader();
        if (old != null && !old.uuid().equals(member.uuid())) {
            clan.role(old.uuid(), ClanRole.OFFICER);
        }
        clan.role(member.uuid(), ClanRole.LEADER);
        saveNow(clan);
        broadcast(clan, "new-leader", "player", member.name());
        messages.send(sender, "admin-leader-set", "clan", clan.name(), "player", member.name());
    }

    public void adminKick(CommandSender sender, Clan clan, Clan.Member member) {
        boolean wasLeader = member.role() == ClanRole.LEADER;
        broadcast(clan, "kicked", "player", member.name(), "actor", sender.getName());
        removeMember(clan, member.uuid());
        if (clan.size() == 0) {
            removeClan(clan);
        } else if (wasLeader) {
            // the oldest officer (or member) takes over so the clan always has a leader
            Clan.Member next = clan.members().get(0);
            clan.role(next.uuid(), ClanRole.LEADER);
            broadcast(clan, "new-leader", "player", next.name());
            saveNow(clan);
        } else {
            saveNow(clan);
        }
        messages.send(sender, "admin-kicked", "clan", clan.name(), "player", member.name());
    }

    public boolean adminAddMember(CommandSender sender, Clan clan, UUID uuid, String name) {
        if (byMember.containsKey(uuid)) {
            messages.send(sender, "target-in-clan", "player", name);
            return false;
        }
        join(clan, uuid, name);
        messages.send(sender, "admin-added", "clan", clan.name(), "player", name);
        return true;
    }

    public void adminBank(CommandSender sender, Clan clan, String mode, double amount) {
        switch (mode.toLowerCase(Locale.ROOT)) {
            case "add" -> clan.bank(clan.bank() + amount);
            case "take" -> clan.bank(clan.bank() - amount);
            default -> clan.bank(amount);
        }
        saveNow(clan);
        messages.send(sender, "admin-bank-set", "clan", clan.name(), "bank", format(clan.bank()));
    }

    /** Sets an upgrade level directly (0..max); the chest refuses to shrink over stored items. */
    public boolean adminUpgrade(CommandSender sender, Clan clan, Upgrade upgrade, int level) {
        int target = Math.max(0, Math.min(upgradeMax(upgrade), level));
        if (upgrade == Upgrade.CHEST) {
            int base = Math.max(1, Math.min(6, config().getInt("upgrades.chest.base-rows", 1)));
            if (!chests.fits(clan, base + target)) {
                messages.send(sender, "admin-chest-too-small", "clan", clan.name());
                return false;
            }
        }
        applyUpgradeLevel(clan, upgrade, target);
        saveNow(clan);
        messages.send(sender, "admin-upgrade-set", "clan", clan.name(), "upgrade", upgradeName(upgrade),
                "level", String.valueOf(upgradeLevel(clan, upgrade)));
        return true;
    }

    // ── listeners ──

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (!chatMode.contains(player.getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        String message = PlainTextComponentSerializer.plainText().serialize(event.message());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                chat(player, message);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        refreshMember(player);
        Clan clan = byMember.get(player.getUniqueId());
        if (clan != null && clan.flag(ClanFlag.JOIN_QUIT_ALERTS)) {
            alert(clan, player, "member-online-alert");
        }
        if (clan != null && hasRole(player, clan, ClanRole.OFFICER)) {
            int pending = requestsOf(clan).size();
            if (pending > 0) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> messages.send(player, "requests-pending",
                        "count", String.valueOf(pending)), 40L);
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        refreshMember(player);
        chatMode.remove(player.getUniqueId());
        Clan clan = byMember.get(player.getUniqueId());
        if (clan != null && clan.flag(ClanFlag.JOIN_QUIT_ALERTS)) {
            alert(clan, player, "member-offline-alert");
        }
    }

    private void alert(Clan clan, Player subject, String key) {
        for (UUID uuid : clan.memberIds()) {
            Player member = Bukkit.getPlayer(uuid);
            if (member != null && !member.equals(subject)) {
                messages.send(member, key, "player", subject.getName());
            }
        }
    }
}
