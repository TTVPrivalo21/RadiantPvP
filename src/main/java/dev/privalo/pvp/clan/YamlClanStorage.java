package dev.privalo.pvp.clan;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * YAML fallback: data/clans.yml kept in memory and rewritten after each change. Keys added in 1.2.0 are
 * optional when reading, so 1.1.0 files load unchanged (the old "friendly-fire" key becomes the flag).
 */
public final class YamlClanStorage implements ClanStorage {

    private final File file;
    private YamlConfiguration yaml = new YamlConfiguration();

    public YamlClanStorage(File file) {
        this.file = file;
    }

    @Override
    public void open() throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("No se pudo crear " + parent);
        }
        yaml = new YamlConfiguration();
        if (file.isFile()) {
            yaml.load(file);
        }
    }

    @Override
    public List<Clan.Snapshot> loadAll() {
        List<Clan.Snapshot> list = new ArrayList<>();
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection s = yaml.getConfigurationSection(key);
            if (s == null) {
                continue;
            }
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            List<Clan.MemberSnapshot> members = new ArrayList<>();
            ConfigurationSection ms = s.getConfigurationSection("members");
            if (ms != null) {
                for (String raw : ms.getKeys(false)) {
                    try {
                        members.add(new Clan.MemberSnapshot(UUID.fromString(raw), ms.getString(raw + ".name", "?"),
                                ClanRole.parse(ms.getString(raw + ".role")), ms.getInt(raw + ".elo", 1000), ms.getLong(raw + ".joined")));
                    } catch (IllegalArgumentException ignored) {
                        // a member key that is not a UUID was added by hand: skip it
                    }
                }
            }
            String flags = s.getString("flags", "");
            if (flags.isBlank()) {
                flags = ClanFlag.FRIENDLY_FIRE.key() + "=" + (s.getBoolean("friendly-fire") ? "1" : "0");
            }
            list.add(new Clan.Snapshot(id, s.getString("name", "?"), s.getString("tag", "?"), s.getLong("created"), flags,
                    s.getInt("kills"), s.getInt("deaths"), s.getInt("duel-wins"), s.getInt("war-kills"), s.getInt("war-points"),
                    s.getDouble("bank"), s.getInt("level", 1), s.getInt("slots-level"), s.getInt("chest-level"),
                    s.getString("home", ""), s.getString("banner", ""), s.getString("chest", ""),
                    s.getString("allies", ""), s.getString("enemies", ""), members));
        }
        return list;
    }

    @Override
    public void save(List<Clan.Snapshot> clans) throws IOException {
        if (clans.isEmpty()) {
            return;
        }
        for (Clan.Snapshot clan : clans) {
            String base = clan.id().toString();
            yaml.set(base, null);
            yaml.set(base + ".name", clan.name());
            yaml.set(base + ".tag", clan.tag());
            yaml.set(base + ".created", clan.created());
            yaml.set(base + ".flags", clan.flags());
            yaml.set(base + ".kills", clan.kills());
            yaml.set(base + ".deaths", clan.deaths());
            yaml.set(base + ".duel-wins", clan.duelWins());
            yaml.set(base + ".war-kills", clan.warKills());
            yaml.set(base + ".war-points", clan.warPoints());
            yaml.set(base + ".bank", clan.bank());
            yaml.set(base + ".level", clan.level());
            yaml.set(base + ".slots-level", clan.slotsLevel());
            yaml.set(base + ".chest-level", clan.chestLevel());
            yaml.set(base + ".home", clan.home());
            yaml.set(base + ".banner", clan.banner());
            yaml.set(base + ".chest", clan.chest());
            yaml.set(base + ".allies", clan.allies());
            yaml.set(base + ".enemies", clan.enemies());
            for (Clan.MemberSnapshot m : clan.members()) {
                String path = base + ".members." + m.uuid();
                yaml.set(path + ".name", m.name());
                yaml.set(path + ".role", m.role().name());
                yaml.set(path + ".elo", m.elo());
                yaml.set(path + ".joined", m.joined());
            }
        }
        yaml.save(file);
    }

    @Override
    public void delete(UUID clanId) throws IOException {
        yaml.set(clanId.toString(), null);
        yaml.save(file);
    }

    @Override
    public String name() {
        return "YAML";
    }
}
