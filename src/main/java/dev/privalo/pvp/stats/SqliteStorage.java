package dev.privalo.pvp.stats;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** SQLite backend (driver bundled with Paper). One connection, used only from the stats thread. */
public final class SqliteStorage implements StatsStorage {

    private static final String COLUMNS = "uuid, name, kills, deaths, streak, best_streak, duel_wins, duel_losses, elo, points, bounty, hud";

    private final File file;
    private Connection connection;

    public SqliteStorage(File file) {
        this.file = file;
    }

    @Override
    public void open() throws Exception {
        Class.forName("org.sqlite.JDBC");
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new SQLException("No se pudo crear " + parent);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("CREATE TABLE IF NOT EXISTS radiantpvp_stats ("
                    + "uuid TEXT PRIMARY KEY, name TEXT NOT NULL, kills INTEGER NOT NULL DEFAULT 0, "
                    + "deaths INTEGER NOT NULL DEFAULT 0, streak INTEGER NOT NULL DEFAULT 0, "
                    + "best_streak INTEGER NOT NULL DEFAULT 0, duel_wins INTEGER NOT NULL DEFAULT 0, "
                    + "duel_losses INTEGER NOT NULL DEFAULT 0, elo INTEGER NOT NULL DEFAULT 1000, "
                    + "points REAL NOT NULL DEFAULT 0, bounty REAL NOT NULL DEFAULT 0, hud INTEGER NOT NULL DEFAULT 1)");
            statement.execute("CREATE INDEX IF NOT EXISTS radiantpvp_stats_name ON radiantpvp_stats (name COLLATE NOCASE)");
        }
    }

    @Override
    public PlayerStats load(UUID uuid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM radiantpvp_stats WHERE uuid = ?")) {
            statement.setString(1, uuid.toString());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    @Override
    public PlayerStats findByName(String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM radiantpvp_stats WHERE name = ? COLLATE NOCASE LIMIT 1")) {
            statement.setString(1, name);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    @Override
    public void saveAll(Collection<PlayerStats> stats) throws SQLException {
        if (stats.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO radiantpvp_stats (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?) "
                        + "ON CONFLICT(uuid) DO UPDATE SET name=excluded.name, kills=excluded.kills, deaths=excluded.deaths, "
                        + "streak=excluded.streak, best_streak=excluded.best_streak, duel_wins=excluded.duel_wins, "
                        + "duel_losses=excluded.duel_losses, elo=excluded.elo, points=excluded.points, "
                        + "bounty=excluded.bounty, hud=excluded.hud")) {
            for (PlayerStats s : stats) {
                statement.setString(1, s.uuid().toString());
                statement.setString(2, s.name());
                statement.setInt(3, s.kills());
                statement.setInt(4, s.deaths());
                statement.setInt(5, s.streak());
                statement.setInt(6, s.bestStreak());
                statement.setInt(7, s.duelWins());
                statement.setInt(8, s.duelLosses());
                statement.setInt(9, s.elo());
                statement.setDouble(10, s.points());
                statement.setDouble(11, s.bounty());
                statement.setInt(12, s.hud() ? 1 : 0);
                statement.addBatch();
            }
            statement.executeBatch();
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    @Override
    public List<PlayerStats> top(TopStat stat, int limit) throws SQLException {
        List<PlayerStats> list = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM radiantpvp_stats ORDER BY " + stat.sql() + " DESC, name ASC LIMIT ?")) {
            statement.setInt(1, limit);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    list.add(read(rs));
                }
            }
        }
        return list;
    }

    @Override
    public void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // closing on shutdown: nothing else can be done with a failing connection
            }
            connection = null;
        }
    }

    @Override
    public String name() {
        return "SQLite";
    }

    /** Shared connection (clans use the same database); only touch it from the stats thread. */
    public Connection connection() {
        return connection;
    }

    private static PlayerStats read(ResultSet rs) throws SQLException {
        return new PlayerStats(UUID.fromString(rs.getString("uuid")), rs.getString("name"), rs.getInt("kills"),
                rs.getInt("deaths"), rs.getInt("streak"), rs.getInt("best_streak"), rs.getInt("duel_wins"),
                rs.getInt("duel_losses"), rs.getInt("elo"), rs.getDouble("points"), rs.getDouble("bounty"),
                rs.getInt("hud") != 0);
    }
}
