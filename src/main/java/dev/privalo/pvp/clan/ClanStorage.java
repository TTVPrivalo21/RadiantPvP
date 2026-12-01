package dev.privalo.pvp.clan;

import java.util.List;
import java.util.UUID;

/** Clan persistence. Every call runs on the shared stats thread. */
public interface ClanStorage {

    void open() throws Exception;

    List<Clan.Snapshot> loadAll() throws Exception;

    void save(List<Clan.Snapshot> clans) throws Exception;

    void delete(UUID clanId) throws Exception;

    String name();
}
