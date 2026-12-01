package dev.privalo.pvp.event;

import dev.privalo.pvp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

/** Red BossBar shown to the whole server or to one world, keeping late joiners and world changes in sync. */
public final class EventBar {

    private final BossBar bar = BossBar.bossBar(Text.parse(""), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
    private final Set<UUID> viewers = new HashSet<>();

    /** Updates text/progress and the audience; {@code world} null = every online player. */
    public void update(String text, float progress, World world) {
        bar.name(Text.parse(text));
        bar.progress(Math.max(0f, Math.min(1f, progress)));
        Set<UUID> wanted = new HashSet<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (world == null || player.getWorld().equals(world)) {
                wanted.add(player.getUniqueId());
                if (viewers.add(player.getUniqueId())) {
                    player.showBossBar(bar);
                }
            }
        }
        Iterator<UUID> iterator = viewers.iterator();
        while (iterator.hasNext()) {
            UUID uuid = iterator.next();
            if (!wanted.contains(uuid)) {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null) {
                    player.hideBossBar(bar);
                }
                iterator.remove();
            }
        }
    }

    public void hide() {
        for (UUID uuid : viewers) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.hideBossBar(bar);
            }
        }
        viewers.clear();
    }
}
