package dev.privalo.pvp.clan;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Clans in stats.db, sharing the stats connection and thread. */
public final class SqliteClanStorage implements ClanStorage {

    private final Connection connection;

    public SqliteClanStorage(Connection connection) {
        this.connection = connection;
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
        Map<String, Clan.Snapshot> clans = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT id, name, tag, created, friendly_fire, kills, deaths, duel_wins FROM radiantpvp_clans")) {
            while (rs.next()) {
                String id = rs.getString("id");
                clans.put(id, new Clan.Snapshot(UUID.fromString(id), rs.getString("name"), rs.getString("tag"), rs.getLong("created"),
                        rs.getInt("friendly_fire") != 0, rs.getInt("kills"), rs.getInt("deaths"), rs.getInt("duel_wins"),
                        members.getOrDefault(id, List.of())));
            }
        }
        return new ArrayList<>(clans.values());
    }

    @Override
    public void save(List<Clan.Snapshot> clans) throws SQLException {
        if (clans.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement upsert = connection.prepareStatement("INSERT INTO radiantpvp_clans "
                + "(id, name, tag, created, friendly_fire, kills, deaths, duel_wins) VALUES (?,?,?,?,?,?,?,?) "
                + "ON CONFLICT(id) DO UPDATE SET name=excluded.name, tag=excluded.tag, friendly_fire=excluded.friendly_fire, "
                + "kills=excluded.kills, deaths=excluded.deaths, duel_wins=excluded.duel_wins");
             PreparedStatement clear = connection.prepareStatement("DELETE FROM radiantpvp_clan_members WHERE clan_id = ?");
             PreparedStatement member = connection.prepareStatement("INSERT OR REPLACE INTO radiantpvp_clan_members "
                     + "(uuid, clan_id, name, role, elo, joined) VALUES (?,?,?,?,?,?)")) {
            for (Clan.Snapshot clan : clans) {
                upsert.setString(1, clan.id().toString());
                upsert.setString(2, clan.name());
                upsert.setString(3, clan.tag());
                upsert.setLong(4, clan.created());
                upsert.setInt(5, clan.friendlyFire() ? 1 : 0);
                upsert.setInt(6, clan.kills());
                upsert.setInt(7, clan.deaths());
                upsert.setInt(8, clan.duelWins());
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
