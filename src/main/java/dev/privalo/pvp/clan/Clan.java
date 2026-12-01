package dev.privalo.pvp.clan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A clan and its members (main-thread object; {@link #snapshot()} copies go to the storage thread). */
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

    /** Immutable copy written by the storages. */
    public record Snapshot(UUID id, String name, String tag, long created, boolean friendlyFire, int kills, int deaths,
                           int duelWins, List<MemberSnapshot> members) {
    }

    /** Immutable member copy. */
    public record MemberSnapshot(UUID uuid, String name, ClanRole role, int elo, long joined) {
    }

    private final UUID id;
    private final String name;
    private final String tag;
    private final long created;
    private boolean friendlyFire;
    private int kills;
    private int deaths;
    private int duelWins;
    private final Map<UUID, Member> members = new LinkedHashMap<>();
    private boolean dirty;

    public Clan(UUID id, String name, String tag, long created, boolean friendlyFire, int kills, int deaths, int duelWins) {
        this.id = id;
        this.name = name;
        this.tag = tag;
        this.created = created;
        this.friendlyFire = friendlyFire;
        this.kills = kills;
        this.deaths = deaths;
        this.duelWins = duelWins;
    }

    public static Clan fromSnapshot(Snapshot s) {
        Clan clan = new Clan(s.id(), s.name(), s.tag(), s.created(), s.friendlyFire(), s.kills(), s.deaths(), s.duelWins());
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
        return new Snapshot(id, name, tag, created, friendlyFire, kills, deaths, duelWins, list);
    }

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

    public boolean friendlyFire() {
        return friendlyFire;
    }

    public void friendlyFire(boolean value) {
        friendlyFire = value;
        dirty = true;
    }

    public int kills() {
        return kills;
    }

    public int deaths() {
        return deaths;
    }

    public int duelWins() {
        return duelWins;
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
        list.sort(Comparator.comparingInt((Member m) -> -m.role.weight()).thenComparing(m -> m.name.toLowerCase()));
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

    public void clean() {
        dirty = false;
    }
}
