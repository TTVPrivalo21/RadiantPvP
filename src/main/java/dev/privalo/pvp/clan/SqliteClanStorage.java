package dev.privalo.pvp.clan;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Clans in stats.db, sharing the stats connection and thread. Columns added after 1.1.0 are created with
 * ALTER TABLE ... ADD COLUMN when missing, so existing databases are migrated in place without losing data.
 */
public final class SqliteClanStorage implements ClanStorage {

    /** Columns added in 1.2.0: name → definition (with a default so old rows stay valid). */
    private static final Map<String, String> MIGRATIONS = new LinkedHashMap<>();

    static {
        MIGRATIONS.put("flags", "TEXT NOT NULL DEFAULT ''");
        MIGRATIONS.put("war_kills", "INTEGER NOT NULL DEFAULT 0");
        MIGRATIONS.put("war_points", "INTEGER NOT NULL DEFAULT 0");
        MIGRATIONS.put("bank", "REAL NOT NULL DEFAULT 0");
        MIGRATIONS.put("level", "INTEGER NOT NULL DEFAULT 1");
        MIGRATIONS.put("slots_level", "INTEGER NOT NULL DEFAULT 0");
        MIGRATIONS.put("chest_level", "INTEGER NOT NULL DEFAULT 0");
        MIGRATIONS.put("home", "TEXT NOT NULL DEFAULT ''");
        MIGRATIONS.put("banner", "TEXT NOT NULL DEFAULT ''");
        MIGRATIONS.put("chest", "TEXT NOT NULL DEFAULT ''");
        MIGRATIONS.put("allies", "TEXT NOT NULL DEFAULT ''");
        MIGRATIONS.put("enemies", "TEXT NOT NULL DEFAULT ''");
    }

    private static final String COLUMNS = "id, name, tag, created, friendly_fire, kills, deaths, duel_wins, flags, war_kills, "
            + "war_points, bank, level, slots_level, chest_level, home, banner, chest, allies, enemies";

    private final Connection connection;
    private final Logger logger;

    public SqliteClanStorage(Connection connection, Logger logger) {
        this.connection = connection;
        this.logger = logger;
    }

    @Override
    public void open() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS radiantpvp_clans (id TEXT PRIMARY KEY, name TEXT NOT NULL, "
                    + "tag TEXT NOT NULL, created INTEGER NOT NULL, friendly_fire INTEGER NOT NULL DEFAULT 0, "
                    + "kills INTEGER NOT NULL DEFAULT 0, deaths INTEGER NOT NULL DEFAULT 0, duel_wins INTEGER NOT NULL DEFAULT 0)");
            statement.execute("CREATE TABLE IF NOT EXISTS radiantpvp_clan_members (uuid TEXT PRIMARY KEY, clan_id TEXT NOT NULL, "
                    + "name TEXT NOT NULL, role TEXT NOT NULL, elo INTEGER NOT NULL DEFAULT 1000, joined INTEGER NOT NULL)");
            statement.execute("CREATE INDEX IF NOT EXISTS radiantpvp_clan_members_clan ON radiantpvp_clan_members (clan_id)");
        }
        migrate();
    }

    private void migrate() throws SQLException {
        Set<String> existing = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA table_info(radiantpvp_clans)")) {
            while (rs.next()) {
                existing.add(rs.getString("name").toLowerCase());
            }
        }
        List<String> added = new ArrayList<>();
        try (Statement statement = connection.createStatement()) {
            for (Map.Entry<String, String> column : MIGRATIONS.entrySet()) {
                if (!existing.contains(column.getKey())) {
                    statement.execute("ALTER TABLE radiantpvp_clans ADD COLUMN " + column.getKey() + " " + column.getValue());
                    added.add(column.getKey());
                }
            }
        }
        if (!added.isEmpty()) {
            logger.info("Clanes: tabla migrada a 1.2.0 (+" + added.size() + " columnas: " + String.join(", ", added) + ").");
        }
    }

    @Override
    public List<Clan.Snapshot> loadAll() throws SQLException {
        Map<String, List<Clan.MemberSnapshot>> members = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT uuid, clan_id, name, role, elo, joined FROM radiantpvp_clan_members")) {
            while (rs.next()) {
                members.computeIfAbsent(rs.getString("clan_id"), k -> new ArrayList<>()).add(new Clan.MemberSnapshot(
                        UUID.fromString(rs.getString("uuid")), rs.getString("name"), ClanRole.parse(rs.getString("role")),
                        rs.getInt("elo"), rs.getLong("joined")));
            }
        }
        List<Clan.Snapshot> clans = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT " + COLUMNS + " FROM radiantpvp_clans")) {
            while (rs.next()) {
                String id = rs.getString("id");
                String flags = rs.getString("flags");
                if (flags == null || flags.isBlank()) {
                    // 1.1.0 row: only friendly fire existed
                    flags = ClanFlag.FRIENDLY_FIRE.key() + "=" + (rs.getInt("friendly_fire") != 0 ? "1" : "0");
                }
                clans.add(new Clan.Snapshot(UUID.fromString(id), rs.getString("name"), rs.getString("tag"), rs.getLong("created"),
                        flags, rs.getInt("kills"), rs.getInt("deaths"), rs.getInt("duel_wins"), rs.getInt("war_kills"),
                        rs.getInt("war_points"), rs.getDouble("bank"), rs.getInt("level"), rs.getInt("slots_level"),
                        rs.getInt("chest_level"), rs.getString("home"), rs.getString("banner"), rs.getString("chest"),
                        rs.getString("allies"), rs.getString("enemies"), members.getOrDefault(id, List.of())));
            }
        }
        return clans;
    }

    @Override
    public void save(List<Clan.Snapshot> clans) throws SQLException {
        if (clans.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement upsert = connection.prepareStatement("INSERT INTO radiantpvp_clans (" + COLUMNS + ") "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET name=excluded.name, "
                + "tag=excluded.tag, friendly_fire=excluded.friendly_fire, kills=excluded.kills, deaths=excluded.deaths, "
                + "duel_wins=excluded.duel_wins, flags=excluded.flags, war_kills=excluded.war_kills, "
                + "war_points=excluded.war_points, bank=excluded.bank, level=excluded.level, slots_level=excluded.slots_level, "
                + "chest_level=excluded.chest_level, home=excluded.home, banner=excluded.banner, chest=excluded.chest, "
                + "allies=excluded.allies, enemies=excluded.enemies");
             PreparedStatement clear = connection.prepareStatement("DELETE FROM radiantpvp_clan_members WHERE clan_id = ?");
             PreparedStatement member = connection.prepareStatement("INSERT OR REPLACE INTO radiantpvp_clan_members "
                     + "(uuid, clan_id, name, role, elo, joined) VALUES (?,?,?,?,?,?)")) {
            for (Clan.Snapshot clan : clans) {
                int i = 1;
                upsert.setString(i++, clan.id().toString());
                upsert.setString(i++, clan.name());
                upsert.setString(i++, clan.tag());
                upsert.setLong(i++, clan.created());
                upsert.setInt(i++, Clan.decodeFlags(clan.flags()).getOrDefault(ClanFlag.FRIENDLY_FIRE, false) ? 1 : 0);
                upsert.setInt(i++, clan.kills());
                upsert.setInt(i++, clan.deaths());
                upsert.setInt(i++, clan.duelWins());
                upsert.setString(i++, clan.flags());
                upsert.setInt(i++, clan.warKills());
                upsert.setInt(i++, clan.warPoints());
                upsert.setDouble(i++, clan.bank());
                upsert.setInt(i++, clan.level());
                upsert.setInt(i++, clan.slotsLevel());
                upsert.setInt(i++, clan.chestLevel());
                upsert.setString(i++, clan.home());
                upsert.setString(i++, clan.banner());
                upsert.setString(i++, clan.chest());
                upsert.setString(i++, clan.allies());
                upsert.setString(i, clan.enemies());
                upsert.executeUpdate();
                clear.setString(1, clan.id().toString());
                clear.executeUpdate();
                for (Clan.MemberSnapshot m : clan.members()) {
                    member.setString(1, m.uuid().toString());
                    member.setString(2, clan.id().toString());
                    member.setString(3, m.name());
                    member.setString(4, m.role().name());
                    member.setInt(5, m.elo());
                    member.setLong(6, m.joined());
                    member.addBatch();
                }
                member.executeBatch();
            }
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    @Override
    public void delete(UUID clanId) throws SQLException {
        try (PreparedStatement members = connection.prepareStatement("DELETE FROM radiantpvp_clan_members WHERE clan_id = ?");
             PreparedStatement clan = connection.prepareStatement("DELETE FROM radiantpvp_clans WHERE id = ?")) {
            members.setString(1, clanId.toString());
            members.executeUpdate();
            clan.setString(1, clanId.toString());
            clan.executeUpdate();
        }
    }

    @Override
    public String name() {
        return "SQLite";
    }
}
