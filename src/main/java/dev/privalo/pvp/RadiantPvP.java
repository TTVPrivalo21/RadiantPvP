package dev.privalo.pvp;

import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.gui.MenuManager;
import dev.privalo.pvp.combat.CombatListener;
import dev.privalo.pvp.combat.CombatLogger;
import dev.privalo.pvp.combat.CombatManager;
import dev.privalo.pvp.combat.Safezones;
import dev.privalo.pvp.command.BountyCommand;
import dev.privalo.pvp.command.ClanChatCommand;
import dev.privalo.pvp.command.ClanCommand;
import dev.privalo.pvp.command.DuelCommand;
import dev.privalo.pvp.command.PvpCommand;
import dev.privalo.pvp.duel.DuelManager;
import dev.privalo.pvp.event.EventScheduler;
import dev.privalo.pvp.event.KothManager;
import dev.privalo.pvp.event.SupplyDropManager;
import dev.privalo.pvp.hud.HudManager;
import dev.privalo.pvp.stats.StatsManager;
import dev.privalo.pvp.streak.StreakManager;
import dev.privalo.pvp.update.UpdateChecker;
import dev.privalo.pvp.update.Versions;
import dev.privalo.pvp.util.ConfigFile;
import dev.privalo.pvp.util.Currency;
import dev.privalo.pvp.util.Messages;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

/** RadiantPvP: modular competitive PvP core. */
public final class RadiantPvP extends JavaPlugin {

    private final Messages messages = new Messages();
    private final ConfigFile combatFile = new ConfigFile(this, "combat.yml");
    private final ConfigFile streaksFile = new ConfigFile(this, "streaks.yml");
    private final ConfigFile duelsFile = new ConfigFile(this, "duels.yml");
    private final ConfigFile eventsFile = new ConfigFile(this, "events.yml");
    private final ConfigFile clansFile = new ConfigFile(this, "clans.yml");
    private final Set<String> disabledWorlds = new HashSet<>();

    private StatsManager stats;
    private Currency currency;
    private CombatManager combat;
    private Safezones safezones;
    private CombatLogger combatLogger;
    private StreakManager streaks;
    private HudManager hud;
    private DuelManager duels;
    private KothManager koth;
    private SupplyDropManager drops;
    private EventScheduler scheduler;
    private UpdateChecker updates;
    private ClanManager clans;
    private MenuManager menus;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        checkVersion();
        loadFiles();

        stats = new StatsManager(this);
        stats.start();
        currency = new Currency(this);
        combat = new CombatManager(this);
        safezones = new Safezones(this);
        combatLogger = new CombatLogger(this);
        streaks = new StreakManager(this);
        hud = new HudManager(this);
        duels = new DuelManager(this);
        koth = new KothManager(this);
        drops = new SupplyDropManager(this);
        scheduler = new EventScheduler(this);
        updates = new UpdateChecker(this);
        clans = new ClanManager(this);
        menus = new MenuManager(this);
        clans.start();
        applyReload();

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(stats, this);
        pm.registerEvents(new CombatListener(this), this);
        pm.registerEvents(combatLogger, this);
        pm.registerEvents(streaks, this);
        pm.registerEvents(duels, this);
        pm.registerEvents(duels.guard(), this);
        pm.registerEvents(koth, this);
        pm.registerEvents(drops, this);
        pm.registerEvents(updates, this);
        pm.registerEvents(clans, this);
        pm.registerEvents(menus, this);
        pm.registerEvents(clans.chests(), this);
        pm.registerEvents(clans.homes(), this);

        register("pvp", new PvpCommand(this));
        register("duel", new DuelCommand(this));
        register("bounty", new BountyCommand(this));
        register("clan", new ClanCommand(this));
        register("clanchat", new ClanChatCommand(this));

        if (pm.getPlugin("PlaceholderAPI") != null) {
            try {
                new dev.privalo.pvp.hook.PvpExpansion(this).register();
                getLogger().info("PlaceholderAPI detectado: placeholders %radiantpvp_*% registrados.");
            } catch (LinkageError ex) {
                getLogger().warning("No se pudo registrar la expansión de PlaceholderAPI: " + ex.getMessage());
            }
        }
        updates.check();
        getLogger().info("RadiantPvP " + getPluginMeta().getVersion() + " activado.");
    }

    @Override
    public void onDisable() {
        if (scheduler != null) {
            scheduler.shutdown();
        }
        if (duels != null) {
            duels.shutdown();
        }
        if (koth != null) {
            koth.shutdown();
        }
        if (drops != null) {
            drops.shutdown();
        }
        if (combatLogger != null) {
            combatLogger.shutdown();
        }
        if (combat != null) {
            combat.shutdown();
        }
        if (hud != null) {
            hud.shutdown();
        }
        if (menus != null) {
            menus.closeAll();
        }
        if (clans != null) {
            // queues the clan save on the stats thread before it shuts down
            clans.shutdown();
        }
        if (stats != null) {
            stats.shutdown();
        }
    }

    private void register(String name, TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Comando /" + name + " no declarado en plugin.yml");
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    private void loadFiles() {
        reloadConfig();
        messages.load(getConfig());
        combatFile.load();
        streaksFile.load();
        duelsFile.load();
        eventsFile.load();
        clansFile.load();
        disabledWorlds.clear();
        for (String world : getConfig().getStringList("disabled-worlds")) {
            disabledWorlds.add(world.toLowerCase(java.util.Locale.ROOT));
        }
    }

    private void applyReload() {
        currency.reload();
        combat.reload();
        safezones.reload();
        hud.reload();
        duels.reload();
        koth.reload();
        scheduler.reload();
    }

    /** /pvp reload: every YAML file and every module. Returns the time it took in ms. */
    public long reloadAll() {
        long start = System.currentTimeMillis();
        loadFiles();
        stats.reload();
        applyReload();
        clans.reload();
        updates.check();
        return System.currentTimeMillis() - start;
    }

    /**
     * Compares the jar version with plugins/RadiantPvP/.last-version, prints "versión anterior -> versión nueva"
     * (or the first install) when it changed, and only then rewrites the file.
     */
    private void checkVersion() {
        String current = getPluginMeta().getVersion();
        File file = new File(getDataFolder(), ".last-version");
        try {
            Files.createDirectories(getDataFolder().toPath());
            if (!file.isFile()) {
                getLogger().info("RadiantPvP " + current + " instalado por primera vez.");
            } else {
                String previous = Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
                if (previous.equals(current)) {
                    return;
                }
                String direction = Versions.compare(previous, current) > 0 ? "DOWNGRADE" : "ACTUALIZACIÓN";
                getLogger().warning("============================================================");
                getLogger().warning(" RadiantPvP " + direction + " detectada: " + (previous.isEmpty() ? "desconocida" : previous) + " -> " + current);
                getLogger().warning(" Revisa el README. Las claves nuevas usan su valor por defecto");
                getLogger().warning(" hasta que las añadas a tus archivos .yml.");
                getLogger().warning("============================================================");
            }
            Files.writeString(file.toPath(), current, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            getLogger().warning("No se pudo leer/escribir .last-version: " + ex.getMessage());
        }
    }

    public boolean disabledWorld(World world) {
        return world != null && disabledWorlds.contains(world.getName().toLowerCase(java.util.Locale.ROOT));
    }

    // ── accessors ──

    public Messages msg() {
        return messages;
    }

    public YamlConfiguration combatConfig() {
        return combatFile.get();
    }

    public void saveCombatConfig() {
        combatFile.save();
    }

    public YamlConfiguration streaksConfig() {
        return streaksFile.get();
    }

    public YamlConfiguration duelsConfig() {
        return duelsFile.get();
    }

    public void saveDuelsConfig() {
        duelsFile.save();
    }

    public YamlConfiguration eventsConfig() {
        return eventsFile.get();
    }

    public void saveEventsConfig() {
        eventsFile.save();
    }

    public YamlConfiguration clansConfig() {
        return clansFile.get();
    }

    public ClanManager clans() {
        return clans;
    }

    public MenuManager menus() {
        return menus;
    }

    public StatsManager stats() {
        return stats;
    }

    public Currency currency() {
        return currency;
    }

    public CombatManager combat() {
        return combat;
    }

    public Safezones safezones() {
        return safezones;
    }

    public CombatLogger combatLogger() {
        return combatLogger;
    }

    public StreakManager streaks() {
        return streaks;
    }

    public HudManager hud() {
        return hud;
    }

    public DuelManager duels() {
        return duels;
    }

    public KothManager koth() {
        return koth;
    }

    public SupplyDropManager drops() {
        return drops;
    }

    public EventScheduler scheduler() {
        return scheduler;
    }

    public UpdateChecker updates() {
        return updates;
    }
}
