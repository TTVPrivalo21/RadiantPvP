package dev.privalo.pvp.hook;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.util.Text;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * PlaceholderAPI expansion (only loaded when PlaceholderAPI is installed):
 * %radiantpvp_kills|deaths|kd|streak|best_streak|duel_wins|duel_losses|elo|points|bounty|combat|combat_time|in_duel|combo|hud%
 */
public final class PvpExpansion extends PlaceholderExpansion {

    private final RadiantPvP plugin;

    public PvpExpansion(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "radiantpvp";
    }

    @Override
    public String getAuthor() {
        return "Privalo21";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer offline, String params) {
        if (offline == null || !(offline.getPlayer() instanceof Player player)) {
            return "";
        }
        PlayerStats stats = plugin.stats().get(player);
        return switch (params.toLowerCase(Locale.ROOT)) {
            case "kills" -> String.valueOf(stats.kills());
            case "deaths" -> String.valueOf(stats.deaths());
            case "kd" -> String.format(Locale.ROOT, "%.2f", stats.kd());
            case "streak" -> String.valueOf(stats.streak());
            case "best_streak" -> String.valueOf(stats.bestStreak());
            case "duel_wins" -> String.valueOf(stats.duelWins());
            case "duel_losses" -> String.valueOf(stats.duelLosses());
            case "elo" -> String.valueOf(stats.elo());
            case "points" -> Text.number(stats.points());
            case "bounty" -> plugin.currency().format(stats.bounty());
            case "bounty_raw" -> Text.number(stats.bounty());
            case "combat" -> String.valueOf(plugin.combat().isTagged(player));
            case "combat_time" -> String.valueOf(plugin.combat().remaining(player.getUniqueId()));
            case "in_duel" -> String.valueOf(plugin.duels().inDuel(player));
            case "combo" -> String.valueOf(plugin.hud().combo(player.getUniqueId()));
            case "hud" -> String.valueOf(stats.hud());
            default -> clan(player, params.toLowerCase(Locale.ROOT));
        };
    }

    /** %radiantpvp_clan%, clan_tag, clan_role, clan_members, clan_elo, clan_kills, clan_wins, clan_ff ("" without clan). */
    private String clan(Player player, String params) {
        if (!params.startsWith("clan")) {
            return null;
        }
        dev.privalo.pvp.clan.Clan clan = plugin.clans().clanOf(player.getUniqueId());
        if (clan == null) {
            return "";
        }
        return switch (params) {
            case "clan" -> clan.name();
            case "clan_tag" -> clan.tag();
            case "clan_role" -> plugin.clans().roleName(clan.member(player.getUniqueId()).role());
            case "clan_members" -> String.valueOf(clan.size());
            case "clan_elo" -> String.valueOf(plugin.clans().elo(clan));
            case "clan_kills" -> String.valueOf(clan.kills());
            case "clan_wins" -> String.valueOf(clan.duelWins());
            case "clan_ff" -> String.valueOf(clan.friendlyFire());
            case "clan_deaths" -> String.valueOf(clan.deaths());
            case "clan_kdr" -> String.format(Locale.ROOT, "%.2f", clan.kdr());
            case "clan_bank" -> plugin.clans().format(clan.bank());
            case "clan_bank_raw" -> Text.number(clan.bank());
            case "clan_level" -> String.valueOf(clan.level());
            case "clan_max_members" -> String.valueOf(plugin.clans().maxMembers(clan));
            case "clan_chest_slots" -> String.valueOf(plugin.clans().chests().rows(clan) * 9);
            case "clan_allies" -> String.valueOf(clan.allies().size());
            case "clan_enemies" -> String.valueOf(clan.enemies().size());
            case "clan_ally_list" -> names(clan.allies());
            case "clan_enemy_list" -> names(clan.enemies());
            case "clan_rank" -> String.valueOf(plugin.clans().rank(clan));
            case "clan_war_kills" -> String.valueOf(clan.warKills());
            case "clan_war_points" -> String.valueOf(clan.warPoints());
            case "clan_has_home" -> String.valueOf(!clan.home().isEmpty());
            default -> flag(clan, params);
        };
    }

    /** %radiantpvp_clan_flag_&lt;key&gt;% (e.g. clan_flag_ally-fire) → true/false. */
    private static String flag(dev.privalo.pvp.clan.Clan clan, String params) {
        if (!params.startsWith("clan_flag_")) {
            return null;
        }
        dev.privalo.pvp.clan.ClanFlag flag = dev.privalo.pvp.clan.ClanFlag.parse(params.substring("clan_flag_".length()));
        return flag == null ? null : String.valueOf(clan.flag(flag));
    }

    private String names(java.util.Collection<java.util.UUID> ids) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (dev.privalo.pvp.clan.Clan other : plugin.clans().resolve(ids)) {
            names.add(other.name());
        }
        return names.isEmpty() ? "-" : String.join(", ", names);
    }
}
