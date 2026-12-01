package dev.privalo.pvp.stats;

import java.util.UUID;

/** Mutable per-player PvP statistics (touched only from the main thread; copies go to the storage thread). */
public final class PlayerStats {

    private final UUID uuid;
    private String name;
    private int kills;
    private int deaths;
    private int streak;
    private int bestStreak;
    private int duelWins;
    private int duelLosses;
    private int elo;
    private double points;
    private double bounty;
    private boolean hud;
    private boolean dirty;

    public PlayerStats(UUID uuid, String name, int elo, boolean hud) {
        this.uuid = uuid;
        this.name = name;
        this.elo = elo;
        this.hud = hud;
    }

    /** Full constructor used by the storages. */
    public PlayerStats(UUID uuid, String name, int kills, int deaths, int streak, int bestStreak, int duelWins,
                       int duelLosses, int elo, double points, double bounty, boolean hud) {
        this.uuid = uuid;
        this.name = name;
        this.kills = kills;
        this.deaths = deaths;
        this.streak = streak;
        this.bestStreak = bestStreak;
        this.duelWins = duelWins;
        this.duelLosses = duelLosses;
        this.elo = elo;
        this.points = points;
        this.bounty = bounty;
        this.hud = hud;
    }

    public PlayerStats copy() {
        return new PlayerStats(uuid, name, kills, deaths, streak, bestStreak, duelWins, duelLosses, elo, points, bounty, hud);
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        if (name != null && !name.equals(this.name)) {
            this.name = name;
            dirty = true;
        }
    }

    public int kills() {
        return kills;
    }

    public int deaths() {
        return deaths;
    }

    public int streak() {
        return streak;
    }

    public int bestStreak() {
        return bestStreak;
    }

    public int duelWins() {
        return duelWins;
    }

    public int duelLosses() {
        return duelLosses;
    }

    public int elo() {
        return elo;
    }

    public double points() {
        return points;
    }

    public double bounty() {
        return bounty;
    }

    public boolean hud() {
        return hud;
    }

    public double kd() {
        return deaths == 0 ? kills : (double) kills / deaths;
    }

    /** Kill: +1 kill, +1 streak, best streak updated. Returns the new streak. */
    public int addKill() {
        kills++;
        streak++;
        bestStreak = Math.max(bestStreak, streak);
        dirty = true;
        return streak;
    }

    /** Death: +1 death (optional) and the streak is cut. Returns the streak that was lost. */
    public int addDeath(boolean countDeath) {
        if (countDeath) {
            deaths++;
        }
        int lost = streak;
        streak = 0;
        dirty = true;
        return lost;
    }

    public int resetStreak() {
        int lost = streak;
        streak = 0;
        dirty = true;
        return lost;
    }

    public void addDuelWin() {
        duelWins++;
        dirty = true;
    }

    public void addDuelLoss() {
        duelLosses++;
        dirty = true;
    }

    public void elo(int elo) {
        this.elo = elo;
        dirty = true;
    }

    public void addPoints(double amount) {
        points = Math.max(0, points + amount);
        dirty = true;
    }

    public void bounty(double bounty) {
        this.bounty = Math.max(0, bounty);
        dirty = true;
    }

    public void hud(boolean hud) {
        this.hud = hud;
        dirty = true;
    }

    public boolean dirty() {
        return dirty;
    }

    public void clean() {
        dirty = false;
    }
}
