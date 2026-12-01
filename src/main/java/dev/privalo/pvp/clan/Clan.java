package dev.privalo.pvp.clan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A clan, its members, flags, relations, bank, upgrades, home, banner and chest (main-thread object). */
public final class Clan {

    /** One member entry. {@code elo} is the last known ELO, used while the member is offline. */
    public static final class Member {
        private final UUID uuid;
        private String name;
        private ClanRole role;
        private int elo;
        private final long joined;

        public Member(UUID uuid, String name, ClanRole role, int elo, long joined) {
            this.uuid = uuid;
            this.name = name;
            this.role = role;
            this.elo = elo;
            this.joined = joined;
        }

        public UUID uuid() {
            return uuid;
        }

        public String name() {
            return name;
        }

        public ClanRole role() {
            return role;
        }

        public int elo() {
            return elo;
        }

        public long joined() {
            return joined;
        }
    }

    /** Immutable copy written by the storages (flags, relations and items already encoded as text). */
    public record Snapshot(UUID id, String name, String tag, long created, String flags, int kills, int deaths,
                           int duelWins, int warKills, int warPoints, double bank, int level, int slotsLevel,
                           int chestLevel, String home, String banner, String chest, String allies, String enemies,
                           List<MemberSnapshot> members) {
    }

    /** Immutable member copy. */
    public record MemberSnapshot(UUID uuid, String name, ClanRole role, int elo, long joined) {
    }

    private final UUID id;
    private final String name;
    private final String tag;
    private final long created;
    private final Map<ClanFlag, Boolean> flags = new EnumMap<>(ClanFlag.class);
    private int kills;
    private int deaths;
    private int duelWins;
    private int warKills;
    private int warPoints;
    private double bank;
    private int level = 1;
    private int slotsLevel;
    private int chestLevel;
    private String home = "";
    private String banner = "";
    private String chest = "";
    private final Set<UUID> allies = new LinkedHashSet<>();
    private final Set<UUID> enemies = new LinkedHashSet<>();
    private final Map<UUID, Member> members = new LinkedHashMap<>();
    private boolean dirty;

    public Clan(UUID id, String name, String tag, long created, Map<ClanFlag, Boolean> defaults) {
        this.id = id;
        this.name = name;
        this.tag = tag;
        this.created = created;
        flags.putAll(defaults);
    }

    public static Clan fromSnapshot(Snapshot s, Map<ClanFlag, Boolean> defaults) {
        Clan clan = new Clan(s.id(), s.name(), s.tag(), s.created(), defaults);
        clan.flags.putAll(decodeFlags(s.flags()));
        clan.kills = s.kills();
        clan.deaths = s.deaths();
        clan.duelWins = s.duelWins();
        clan.warKills = s.warKills();
        clan.warPoints = s.warPoints();
        clan.bank = s.bank();
        clan.level = Math.max(1, s.level());
        clan.slotsLevel = Math.max(0, s.slotsLevel());
        clan.chestLevel = Math.max(0, s.chestLevel());
        clan.home = s.home() == null ? "" : s.home();
        clan.banner = s.banner() == null ? "" : s.banner();
        clan.chest = s.chest() == null ? "" : s.chest();
        clan.allies.addAll(decodeIds(s.allies()));
        clan.enemies.addAll(decodeIds(s.enemies()));
        for (MemberSnapshot m : s.members()) {
            clan.members.put(m.uuid(), new Member(m.uuid(), m.name(), m.role(), m.elo(), m.joined()));
        }
        return clan;
    }

    public Snapshot snapshot() {
        List<MemberSnapshot> list = new ArrayList<>();
        for (Member m : members.values()) {
            list.add(new MemberSnapshot(m.uuid, m.name, m.role, m.elo, m.joined));
        }
        return new Snapshot(id, name, tag, created, encodeFlags(flags), kills, deaths, duelWins, warKills, warPoints, bank,
                level, slotsLevel, chestLevel, home, banner, chest, encodeIds(allies), encodeIds(enemies), list);
    }

    // ── encoding helpers (shared by both storages) ──

    /** "friendly-fire=1,ally-fire=0". */
    public static String encodeFlags(Map<ClanFlag, Boolean> flags) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<ClanFlag, Boolean> entry : flags.entrySet()) {
            if (!out.isEmpty()) {
                out.append(',');
            }
            out.append(entry.getKey().key()).append('=').append(entry.getValue() ? '1' : '0');
        }
        return out.toString();
    }

    public static Map<ClanFlag, Boolean> decodeFlags(String text) {
        Map<ClanFlag, Boolean> map = new EnumMap<>(ClanFlag.class);
        if (text == null || text.isBlank()) {
            return map;
        }
        for (String part : text.split(",")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            ClanFlag flag = ClanFlag.parse(part.substring(0, eq));
            if (flag != null) {
                String value = part.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
                map.put(flag, value.equals("1") || value.equals("true"));
            }
        }
        return map;
    }

    public static String encodeIds(Collection<UUID> ids) {
        List<String> parts = new ArrayList<>();
        for (UUID uuid : ids) {
            parts.add(uuid.toString());
        }
        return String.join(",", parts);
    }

    public static List<UUID> decodeIds(String text) {
        List<UUID> list = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return list;
        }
        for (String part : text.split(",")) {
            try {
                list.add(UUID.fromString(part.trim()));
            } catch (IllegalArgumentException ignored) {
                // a damaged id cannot point to any clan: it is dropped
            }
        }
        return list;
    }

    // ── identity ──

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String tag() {
        return tag;
    }

    public long created() {
        return created;
    }

    // ── flags ──

    public boolean flag(ClanFlag flag) {
        return flags.getOrDefault(flag, false);
    }

    public void flag(ClanFlag flag, boolean value) {
        if (flag(flag) != value || !flags.containsKey(flag)) {
            flags.put(flag, value);
            dirty = true;
        }
    }

    public boolean friendlyFire() {
        return flag(ClanFlag.FRIENDLY_FIRE);
    }

    // ── stats ──

    public int kills() {
        return kills;
    }

    public int deaths() {
        return deaths;
    }

    public double kdr() {
        return deaths == 0 ? kills : (double) kills / deaths;
    }

    public int duelWins() {
        return duelWins;
    }

    public int warKills() {
        return warKills;
    }

    public int warPoints() {
        return warPoints;
    }

    public void addKill() {
        kills++;
        dirty = true;
    }

    public void addDeath() {
        deaths++;
        dirty = true;
    }

    public void addDuelWin() {
        duelWins++;
        dirty = true;
    }

    public void addWarKill(int points) {
        warKills++;
        warPoints += Math.max(0, points);
        dirty = true;
    }

    // ── economy / upgrades ──

    public double bank() {
        return bank;
    }

    public void bank(double value) {
        bank = Math.max(0, value);
        dirty = true;
    }

    public int level() {
        return level;
    }

    public void level(int value) {
        level = Math.max(1, value);
        dirty = true;
    }

    public int slotsLevel() {
        return slotsLevel;
    }

    public void slotsLevel(int value) {
        slotsLevel = Math.max(0, value);
        dirty = true;
    }

    public int chestLevel() {
        return chestLevel;
    }

    public void chestLevel(int value) {
        chestLevel = Math.max(0, value);
        dirty = true;
    }

    // ── home / banner / chest ──

    public String home() {
        return home;
    }

    public void home(String value) {
        home = value == null ? "" : value;
        dirty = true;
    }

    public String banner() {
        return banner;
    }

    public void banner(String value) {
        banner = value == null ? "" : value;
        dirty = true;
    }

    public String chest() {
        return chest;
    }

    public void chest(String value) {
        String next = value == null ? "" : value;
        if (!next.equals(chest)) {
            chest = next;
            dirty = true;
        }
    }

    // ── relations ──

    public Set<UUID> allies() {
        return allies;
    }

    public Set<UUID> enemies() {
        return enemies;
    }

    public void ally(UUID other, boolean value) {
        if (value ? allies.add(other) : allies.remove(other)) {
            dirty = true;
        }
    }

    public void enemy(UUID other, boolean value) {
        if (value ? enemies.add(other) : enemies.remove(other)) {
            dirty = true;
        }
    }

    // ── members ──

    public Member member(UUID uuid) {
        return members.get(uuid);
    }

    public boolean isMember(UUID uuid) {
        return members.containsKey(uuid);
    }

    public int size() {
        return members.size();
    }

    /** Members sorted by rank, then name. */
    public List<Member> members() {
        List<Member> list = new ArrayList<>(members.values());
        list.sort(Comparator.comparingInt((Member m) -> -m.role.weight()).thenComparing(m -> m.name.toLowerCase(Locale.ROOT)));
        return list;
    }

    public Collection<UUID> memberIds() {
        return members.keySet();
    }

    public Member leader() {
        for (Member member : members.values()) {
            if (member.role == ClanRole.LEADER) {
                return member;
            }
        }
        return null;
    }

    public Member byName(String name) {
        for (Member member : members.values()) {
            if (member.name.equalsIgnoreCase(name)) {
                return member;
            }
        }
        return null;
    }

    public void add(UUID uuid, String name, ClanRole role, int elo) {
        members.put(uuid, new Member(uuid, name, role, elo, System.currentTimeMillis()));
        dirty = true;
    }

    public void remove(UUID uuid) {
        if (members.remove(uuid) != null) {
            dirty = true;
        }
    }

    public void role(UUID uuid, ClanRole role) {
        Member member = members.get(uuid);
        if (member != null && member.role != role) {
            member.role = role;
            dirty = true;
        }
    }

    /** Refreshes a member's name / ELO snapshot (join, quit, periodic flush). */
    public void refresh(UUID uuid, String name, int elo) {
        Member member = members.get(uuid);
        if (member == null) {
            return;
        }
        if (name != null && !name.equals(member.name)) {
            member.name = name;
            dirty = true;
        }
        if (member.elo != elo) {
            member.elo = elo;
            dirty = true;
        }
    }

    public boolean dirty() {
        return dirty;
    }

    public void markDirty() {
        dirty = true;
    }

    public void clean() {
        dirty = false;
    }
}
