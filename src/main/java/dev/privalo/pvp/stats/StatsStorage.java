package dev.privalo.pvp.stats;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Storage backend. All methods are called from the single stats thread. */
public interface StatsStorage {

    /** Opens the backend; throws when it cannot be used (the caller falls back to YAML). */
    void open() throws Exception;

    /** Stats of a player, or null when unknown. */
    PlayerStats load(UUID uuid) throws Exception;

    /** Stats of a player by (case-insensitive) last known name, or null. */
    PlayerStats findByName(String name) throws Exception;

    void saveAll(Collection<PlayerStats> stats) throws Exception;

    /** Best {@code limit} players ordered by the stat, highest first. */
    List<PlayerStats> top(TopStat stat, int limit) throws Exception;

    void close();

    String name();
}
