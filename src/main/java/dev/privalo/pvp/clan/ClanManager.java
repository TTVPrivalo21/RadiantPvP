package dev.privalo.pvp.clan;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.stats.SqliteStorage;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Clans: creation, invitations, ranks, friendly fire, clan chat and clan stats. All clans live in memory;
 * changes are written asynchronously on the stats thread (same SQLite database or data/clans.yml).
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

    /** A pending invitation. */
    public record Invite(UUID clanId, String inviter, long expiresAt) {
    }

    private final RadiantPvP plugin;
    private final Messages messages = new Messages();
    private final Map<UUID, Clan> clans = new LinkedHashMap<>();
    private final Map<UUID, Clan> byMember = new HashMap<>();
    private final Map<UUID, Map<UUID, Invite>> invites = new HashMap<>();
    private final Map<String, Long> inviteCooldowns = new HashMap<>();
    private final Set<UUID> chatMode = ConcurrentHashMap.newKeySet();
    private ClanStorage storage;
    private BukkitTask flushTask;

    public ClanManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public YamlConfiguration config() {
        return plugin.clansConfig();
    }

    public Messages msg() {
        return messages;
    }

    public boolean enabled() {
        return config().getBoolean("enabled", true);
    }

    // ── lifecycle ──

    public void start() {
        storage = plugin.stats().storage() instanceof SqliteStorage sqlite
                ? new SqliteClanStorage(sqlite.connection())
                : new YamlClanStorage(new File(plugin.getDataFolder(), "data/clans.yml"));
        try {
            List<Clan.Snapshot> loaded = plugin.stats().blocking(() -> {
                storage.open();
                return storage.loadAll();
            });
            for (Clan.Snapshot snapshot : loaded) {
                index(Clan.fromSnapshot(snapshot));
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

    private void index(Clan clan) {
        clans.put(clan.id(), clan);
        for (UUID member : clan.memberIds()) {
            byMember.put(member, clan);
        }
    }

    /** Writes changed clans (with fresh ELO of online members) on the storage thread. */
    public void flush() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            refreshMember(player);
        }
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
        flush();
        chatMode.clear();
        invites.clear();
    }

    private void saveNow(Clan clan) {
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

    public int maxMembers() {
        return Math.max(2, Math.min(28, config().getInt("max-members", 10)));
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

    public String sortValue(Clan clan, Sort sort) {
        return switch (sort) {
            case WINS -> String.valueOf(clan.duelWins());
            case KILLS -> String.valueOf(clan.kills());
            default -> String.valueOf(elo(clan));
        };
    }

    /** True when both are in the same clan with friendly fire off (damage must be cancelled). */
    public boolean protects(Player attacker, Player victim) {
        if (!enabled() || attacker.equals(victim)) {
            return false;
        }
        Clan clan = byMember.get(attacker.getUniqueId());
        return clan != null && !clan.friendlyFire() && clan.isMember(victim.getUniqueId());
    }

    /** Active (non-expired) invitations of a player. */
    public List<Invite> invitesOf(UUID player) {
        Map<UUID, Invite> map = invites.get(player);
        if (map == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        Iterator<Invite> iterator = map.values().iterator();
        while (iterator.hasNext()) {
            Invite invite = iterator.next();
            if (invite.expiresAt() <= now || !clans.containsKey(invite.clanId())) {
                iterator.remove();
            }
        }
        if (map.isEmpty()) {
            invites.remove(player);
            return List.of();
        }
        return new ArrayList<>(map.values());
    }

    public Clan clan(UUID id) {
        return clans.get(id);
    }

    /** Placeholders shared by messages and GUI items. */
    public String[] placeholders(Clan clan, Player viewer) {
        Clan.Member leader = clan.leader();
        Clan.Member self = viewer == null ? null : clan.member(viewer.getUniqueId());
        return new String[]{"clan", clan.name(), "tag", clan.tag(), "members", String.valueOf(clan.size()),
                "max", String.valueOf(maxMembers()), "leader", leader == null ? "-" : leader.name(),
                "elo", String.valueOf(elo(clan)), "kills", String.valueOf(clan.kills()), "deaths", String.valueOf(clan.deaths()),
                "wins", String.valueOf(clan.duelWins()), "ff", messages.raw(clan.friendlyFire() ? "word-yes" : "word-no"),
                "role", self == null ? "-" : roleName(self.role())};
    }

    private void broadcast(Clan clan, String key, String... kv) {
        for (UUID uuid : clan.memberIds()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                messages.send(player, key, kv);
            }
        }
    }

    private boolean checkEnabled(Player player) {
        if (!enabled()) {
            messages.send(player, "disabled");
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

    private boolean requireRole(Player player, Clan clan, ClanRole role) {
        Clan.Member member = clan.member(player.getUniqueId());
        if (member == null || !member.role().atLeast(role)) {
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

    // ── actions ──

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
        Clan clan = new Clan(UUID.randomUUID(), name, tag, System.currentTimeMillis(),
                config().getBoolean("friendly-fire-default", false), 0, 0, 0);
        clan.add(player.getUniqueId(), player.getName(), ClanRole.LEADER, plugin.stats().get(player).elo());
        index(clan);
        invites.remove(player.getUniqueId());
        saveNow(clan);
        messages.send(player, "created", "clan", name, "tag", tag);
        messages.broadcast("created-broadcast", "player", player.getName(), "clan", name, "tag", tag);
        return true;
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
        if (clan.size() >= maxMembers()) {
            messages.send(player, "clan-full", "max", String.valueOf(maxMembers()));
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
        dev.privalo.pvp.util.Fx.sound(target, "block.note_block.pling:1:1.2");
        return true;
    }

    /** Accepts the invitation of a clan (null = the only/most recent one). */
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
        if (clan.size() >= maxMembers()) {
            messages.send(player, "clan-full", "max", String.valueOf(maxMembers()));
            return false;
        }
        invites.remove(player.getUniqueId());
        clan.add(player.getUniqueId(), player.getName(), ClanRole.MEMBER, plugin.stats().get(player).elo());
        byMember.put(player.getUniqueId(), clan);
        saveNow(clan);
        broadcast(clan, "joined", "player", player.getName());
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
        for (UUID uuid : clan.memberIds()) {
            Player member = Bukkit.getPlayer(uuid);
            if (member != null && clan.member(uuid).role().atLeast(ClanRole.OFFICER)) {
                messages.send(member, "invite-denied-notify", "player", player.getName());
            }
        }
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
        clan.remove(target);
        byMember.remove(target);
        chatMode.remove(target);
        saveNow(clan);
        Player kicked = Bukkit.getPlayer(target);
        if (kicked != null) {
            messages.send(kicked, "kicked-self", "clan", clan.name());
            plugin.menus().closeFor(kicked);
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
        clan.remove(player.getUniqueId());
        byMember.remove(player.getUniqueId());
        chatMode.remove(player.getUniqueId());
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
        broadcast(clan, "disbanded", "clan", clan.name());
        for (UUID uuid : new ArrayList<>(clan.memberIds())) {
            byMember.remove(uuid);
            chatMode.remove(uuid);
            Player member = Bukkit.getPlayer(uuid);
            if (member != null && !member.equals(actor)) {
                plugin.menus().closeFor(member);
            }
        }
        clans.remove(clan.id());
        for (Map<UUID, Invite> map : invites.values()) {
            map.remove(clan.id());
        }
        UUID id = clan.id();
        plugin.stats().async(() -> {
            try {
                storage.delete(id);
            } catch (Exception ex) {
                plugin.getLogger().warning("No se pudo borrar el clan " + id + ": " + ex.getMessage());
            }
        });
        return true;
    }

    public boolean toggleFriendlyFire(Player actor) {
        Clan clan = requireClan(actor);
        if (clan == null || !requireRole(actor, clan, ClanRole.OFFICER)) {
            return false;
        }
        clan.friendlyFire(!clan.friendlyFire());
        saveNow(clan);
        broadcast(clan, clan.friendlyFire() ? "ff-on" : "ff-off", "player", actor.getName());
        return true;
    }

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

    public void sendInfo(org.bukkit.command.CommandSender sender, Clan clan) {
        List<String> names = new ArrayList<>();
        for (Clan.Member member : clan.members()) {
            boolean online = Bukkit.getPlayer(member.uuid()) != null;
            names.add((online ? "<#F87171>" : "<gray>") + member.name() + " <dark_gray>(" + roleName(member.role()) + ")</dark_gray>");
        }
        String[] base = placeholders(clan, sender instanceof Player p ? p : null);
        String[] kv = new String[base.length + 2];
        System.arraycopy(base, 0, kv, 0, base.length);
        kv[base.length] = "list";
        kv[base.length + 1] = String.join("<gray>, </gray>", names);
        messages.sendPlain(sender, "info", kv);
    }

    /** Clan ranking in chat (/clan top, /pvp top clans). */
    public void sendTop(org.bukkit.command.CommandSender sender, Sort sort) {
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

    /** PvP kill between two players: the killer's clan gets a kill, the victim's a death (same clan ignored). */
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
    }

    /** Duel winners: each distinct clan among them gets one win. */
    public void recordDuelWin(Collection<UUID> winners) {
        java.util.Set<Clan> credited = new java.util.HashSet<>();
        for (UUID uuid : winners) {
            Clan clan = byMember.get(uuid);
            if (clan != null && credited.add(clan)) {
                clan.addDuelWin();
            }
        }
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
        refreshMember(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        refreshMember(player);
        chatMode.remove(player.getUniqueId());
    }
}
