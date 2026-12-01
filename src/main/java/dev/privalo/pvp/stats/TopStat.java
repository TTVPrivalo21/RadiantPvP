package dev.privalo.pvp.stats;

import dev.privalo.pvp.util.Text;

import java.util.Comparator;
import java.util.Locale;
import java.util.function.Function;

/** Stats that /pvp top can rank. */
public enum TopStat {
    KILLS("kills", "Kills", "kills", s -> String.valueOf(s.kills()), Comparator.comparingInt(PlayerStats::kills)),
    DEATHS("deaths", "Muertes", "deaths", s -> String.valueOf(s.deaths()), Comparator.comparingInt(PlayerStats::deaths)),
    KD("kd", "K/D", "(CAST(kills AS REAL) / CASE WHEN deaths = 0 THEN 1 ELSE deaths END)",
            s -> String.format(Locale.ROOT, "%.2f", s.kd()), Comparator.comparingDouble(PlayerStats::kd)),
    STREAK("streak", "Racha actual", "streak", s -> String.valueOf(s.streak()), Comparator.comparingInt(PlayerStats::streak)),
    BEST("best", "Racha máxima", "best_streak", s -> String.valueOf(s.bestStreak()), Comparator.comparingInt(PlayerStats::bestStreak)),
    ELO("elo", "ELO", "elo", s -> String.valueOf(s.elo()), Comparator.comparingInt(PlayerStats::elo)),
    DUELS("duels", "Duelos ganados", "duel_wins", s -> String.valueOf(s.duelWins()), Comparator.comparingInt(PlayerStats::duelWins)),
    POINTS("points", "Puntos", "points", s -> Text.number(s.points()), Comparator.comparingDouble(PlayerStats::points));

    private final String id;
    private final String label;
    private final String sql;
    private final Function<PlayerStats, String> value;
    private final Comparator<PlayerStats> comparator;

    TopStat(String id, String label, String sql, Function<PlayerStats, String> value, Comparator<PlayerStats> comparator) {
        this.id = id;
        this.label = label;
        this.sql = sql;
        this.value = value;
        this.comparator = comparator;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** SQL expression to ORDER BY (constant, never user input). */
    public String sql() {
        return sql;
    }

    public String value(PlayerStats stats) {
        return value.apply(stats);
    }

    public Comparator<PlayerStats> comparator() {
        return comparator;
    }

    public static TopStat parse(String text) {
        if (text == null) {
            return KILLS;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (TopStat stat : values()) {
            if (stat.id.equals(lower)) {
                return stat;
            }
        }
        return switch (lower) {
            case "kdr", "k/d" -> KD;
            case "racha" -> STREAK;
            case "best_streak", "maxstreak", "max" -> BEST;
            case "wins", "duelos" -> DUELS;
            default -> null;
        };
    }
}
