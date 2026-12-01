<p align="center">
  <img src="radiantpvp.png" width="320" alt="Radiantpvp logo">
</p>

# RadiantPvP

A modular, lightweight competitive PvP core for **Paper 1.21.x – 26.x** (Java 21).
It uses no resource pack or textures: everything is code, built from MiniMessage in red tones
(`#EF4444` / `#F87171` / `#FCA5A5`), ActionBar, BossBar, and native sounds and particles.

| Module | File | Summary |
|---|---|---|
| Smart CombatLog | `combat.yml` | Combat tag (melee, projectiles, crystals/TNT, harmful potions), red ActionBar + BossBar, logout punishment (KILL / NPC mannequin / NONE), blocked commands, no flight or elytra, safe zones with a soft push-back |
| Streaks & Bounties | `streaks.yml` | Tiered streaks (3, 5, 10, 15+ repeating), effects/points/money/commands, automatic bounty and `/bounty`, anti-farm |
| Duels | `duels.yml` | `/duel` 1v1, 2v2 and FFA, clickable accept/deny, YAML kits or your own inventory (restored afterwards), arenas, countdown, ELO |
| Mini-events | `events.yml` | KOTH and Supply Drop, scheduled or manual, with a red BossBar, capture timer that resets when you leave or take damage, and rewards |
| HUD & Stats | `config.yml` | HUD with damage, rival health and combo (`/pvp hud`); async stats in SQLite (YAML fallback), top lists, PlaceholderAPI |

## Installation
1. Build it (see below) or take `target/RadiantPvP-<version>.jar`.
2. Drop it into `plugins/` and start the server. It creates `config.yml`, `combat.yml`, `streaks.yml`, `duels.yml` and `events.yml`.
3. Optional plugins: **Vault** (+ an economy plugin) for money, **PlaceholderAPI**, **WorldGuard** (regions as safe zones).

## Commands

| Command | Permission | Description |
|---|---|---|
| `/pvp hud` | `radiantpvp.use` | Turn the combat HUD on or off |
| `/pvp stats [player]` | `radiantpvp.use` | Kills, deaths, K/D, streak, best streak, duels, ELO, points, bounty |
| `/pvp top [kills\|deaths\|kd\|streak\|best\|elo\|duels\|points]` | `radiantpvp.use` | Top 10 |
| `/duel <player> [kit]` | `radiantpvp.duel` | 1v1 duel |
| `/duel 2v2 <ally> <rival1> <rival2> [kit]` | `radiantpvp.duel` | 2v2 duel |
| `/duel ffa <p1> <p2> ... [kit]` | `radiantpvp.duel` | Free-for-all (3 to `ffa-max-players`) |
| `/duel accept\|deny [id]`, `/duel cancel`, `/duel kits` | `radiantpvp.duel` | Manage challenges |
| `/bounty <player> <amount>`, `/bounty check <player>`, `/bounty list` | `radiantpvp.bounty` | Bounties |
| `/pvp koth <start [hill]\|stop\|list\|create <name> [radius]\|delete <name>>` | `radiantpvp.admin` | King of the Hill |
| `/pvp drop <start [here]\|stop\|addloc\|clearlocs\|list>` | `radiantpvp.admin` | Supply Drop |
| `/pvp safezone <pos1\|pos2\|create <name>\|delete <name>\|list>` | `radiantpvp.admin` | Safe zones by coordinates |
| `/pvp arena <create\|addspawn\|clearspawns\|delete\|tp\|list> [name]` | `radiantpvp.admin` | Duel arenas |
| `/pvp reload`, `/pvp version` | `radiantpvp.admin` | Reload all YAML files / show info |

`radiantpvp.combat.bypass` means the player is never tagged and never penalised.

## PlaceholderAPI
`%radiantpvp_kills%`, `deaths`, `kd`, `streak`, `best_streak`, `duel_wins`, `duel_losses`, `elo`, `points`,
`bounty`, `bounty_raw`, `combat`, `combat_time`, `in_duel`, `combo`, `hud`.

## How it works
- **Combat logout:** with `punishment: NPC`, a mannequin (villager by default) stays in the world with your armor and health for `lifetime`. If someone kills it, it drops your inventory, the killer gets the kill (and any bounty), and you join again with an empty inventory. Pending punishments survive restarts (`data/combatlog.yml`).
- **Safe zones:** while tagged, walking into a safe zone pushes you back with red particles. Ender pearls and chorus fruit into the zone are cancelled. PvP is disabled inside.
- **Duels:** your inventory, health, food, XP, effects, gamemode and position are saved and restored when the duel ends, or right away if you disconnect. Lethal damage eliminates you without a real death (unless you hold a totem). Outsiders can't interfere. ELO only applies to 1v1 duels.
- **KOTH:** stay alone inside the zone for `capture-time`. When several players are inside it is contested and paused. Leaving or taking damage resets the capture (`reset-on-leave` / `reset-on-damage`).
- **Supply Drop:** the location and countdown are announced, a beam of particles marks the spot, and a locked chest lands. Stay within `unlock-radius` without taking damage for `unlock-time` and it opens with random loot.
- **Stats:** a single dedicated thread does all SQLite/YAML access. Data loads before join and saves every `save-interval` and on quit.

## Versioning and updates
- The plugin starts at `1.0.0` (`pom.xml` → `plugin.yml`). The version is stored in `plugins/RadiantPvP/.last-version`, and when it changes the console prints `previous version -> new version`, or a first-install notice.
- `update-checker` in `config.yml` checks asynchronously against **GitHub** (`TTVPrivalo21/RadiantPvP`) or **Spigot**. With `spigot-resource-id: 0`, it looks the resource up by name on the `spigot-author-url` page. Network errors and 404s are ignored silently. With `notify-admins-on-join: true`, admins get a clickable notice when they join.

## Build
```bash
./build-local.sh          # Maven if installed; otherwise javac against ~/.m2 → target/RadiantPvP-<version>.jar
./validate-yaml.sh        # offline YAML validation (syntax, durations, kits, loot, MiniMessage, message keys)
```
The version is read from `pom.xml` and written into `plugin.yml` automatically (`${project.version}`).

## License
MIT — see `LICENSE`.
