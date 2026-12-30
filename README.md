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
| Clans | `clans.yml` | LEADER/OFFICER/MEMBER ranks, invitations and join requests, flags, alliances and rivalries with war points, clan home, shared chest (9→54 slots), bank and upgrades, banner, clan chat, stats and a full GUI |
| Admin panels (1.2.0) | — | `/pvp admin` (KOTH, Supply Drop, safe zones, arenas, reload) and `/clan admin` (any clan, offline members included) |

## Installation
1. Build it (see below) or take `target/RadiantPvP-<version>.jar`.
2. Drop it into `plugins/` and start the server. It creates `config.yml`, `combat.yml`, `streaks.yml`, `duels.yml`, `events.yml` and `clans.yml`. On updates, keys added in the new version are written into your existing files automatically. Your values, comments and your own kits, tiers, arenas, hills and zones are kept.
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
| `/pvp admin` | `radiantpvp.admin` | Admin GUI: KOTH, Supply Drop, safe zones, arenas, clans, reload |

`radiantpvp.combat.bypass` means the player is never tagged and never penalised.

### Clans (`radiantpvp.clan`, on by default)

| Command | Who | Description |
|---|---|---|
| `/clan` or `/clan gui` | anyone | Opens the main clan menu |
| `/clan create <name> <tag>` | no clan | Creates a clan; you become its leader |
| `/clan invite <player>` | officer+ | Invites a player (with a cooldown; the invite expires after `invite-expire`) |
| `/clan accept [clan]`, `/clan deny [clan]` | invited | Accepts/denies; with several invites and no name it opens the invitations menu |
| `/clan kick <player>` | officer+ | Officers kick members, the leader kicks anyone |
| `/clan promote <player>`, `/clan demote <player>` | leader | Member ⇄ officer |
| `/clan leader <player>` | leader | Hands over leadership (you become an officer) |
| `/clan leave` | member/officer | Leaves the clan (a leader alone in the clan disbands it) |
| `/clan disband` | leader | Opens a confirmation screen and deletes the clan |
| `/clan info [clan]`, `/clan top [elo\|wins\|kills]` | anyone | Clan info / ranking in chat |
| `/clan ff` | per flag | Toggles friendly fire (same as `/clan flags friendly-fire`) |
| `/clan chat [message]`, `/c [message]` | member | Clan chat; with no text it toggles chat mode (everything you type goes to the clan) |
| `/clan join <clan>` | no clan | Joins directly if the clan has `open-join`; otherwise sends a join request |
| `/clan requests` | officer+ | Join requests menu (left click accepts, right click denies) |
| `/clan flags [flag]` | per flag | Flags GUI, or toggles one flag |
| `/clan ally\|unally <clan>` | officer+ | Asks for / accepts an alliance (mutual) or breaks it |
| `/clan enemy\|unenemy <clan>` | officer+ | Declares / withdraws a rivalry (one-sided) |
| `/clan relations` | member | Alliances and enemies menu |
| `/clan sethome`, `/clan home` | officer+ / member* | Sets / goes to the clan home (warmup; *with the `members-clan-home` flag) |
| `/clan chest` | member* | Shared chest (*officers only with `officers-only-chest`) |
| `/clan deposit\|withdraw <amount>`, `/clan bank` | member / officer+ | Clan bank (Vault, or points without Vault) |
| `/clan upgrades`, `/clan upgrade <slots\|chest\|level>` | officer+ | Buys upgrades with the bank |
| `/clan setbanner`, `/clan getbanner` | officer+ / member | Saves the banner in your hand / gives you a copy |

### Clan administration (`radiantpvp.admin`)
`/clan admin` opens the GUI. Sub-commands, which work on offline members too:
`list` · `info <clan>` · `gui <clan>` · `disband <clan>` · `setleader <clan> <player>` · `kick <clan> <player>` ·
`addmember <clan> <player>` · `bank <clan> [set|add|take <amount>]` · `slots|chest|level <clan> <level>` ·
`chest <clan>` (opens it) · `flags <clan> [flag] [on|off]`.

## Clan GUIs
- **Main menu** (`/clan`). Without a clan it offers *Create a clan*, *Invitations*, *Top clans* and *Join a clan*. With a clan:
  - A summary drawn on **your clan's banner**: level, leader, members, average ELO, kills/deaths/KDR, duels, war, allies, bank and your rank.
  - Buttons for *Members*, *Flags*, *Alliances and enemies*, *Chest*, *Home* (left click goes there, right click sets it here) and *Bank and upgrades*.
  - *Join requests* (officers only) and *Top clans*.
  - *Leave/Disband*, which always asks for confirmation.
- **Flags:** one icon per flag, with its state, a description and the rank needed to change it (`flags.<key>.min-role`): `friendly-fire`, `ally-fire`, `open-join`, `member-join-quit-alerts`, `officers-only-chest` and `members-clan-home`.
- **Alliances and enemies:**
  - The allies row: click to break an alliance (asks for confirmation).
  - The enemies row: click to make peace.
  - Incoming alliance proposals: left click accepts.
  - *Declare relation* opens a list of every clan: left click asks for an alliance, right click declares it an enemy.
- **Bank and upgrades:** quick-amount buttons (left click deposits, right click withdraws) and three upgrades paid from the bank: member slots (+4 per level, up to 28), chest rows (1 → 6, i.e. 9 → 54 slots) and clan level.
- **Join requests:** heads of the players who asked to join; left click accepts, right click denies.
- **Chest:** a live shared inventory (several members can use it at once). It is saved when closed, on every flush and on shutdown, and its size follows the upgrade.
- **Members:** one head per member with rank, ELO and online status. You can only manage someone of lower rank than you. In their menu you can *Promote*, *Demote*, *Kick* (with confirmation) and *Hand over leadership* (with confirmation).
- **Invitations:** each invitation shows the clan, who invited you, its size and the time left. **Left click accepts, right click denies.**
- **Top clans:** up to 28 clans; the hopper cycles the order between ELO → Wins → Kills.
- **Protection:** every GUI uses its own `InventoryHolder`. Any click, shift-click, number key, drag or hopper move is cancelled, and actions run one tick later with a short anti-spam delay. State is cleared when the inventory closes or the player disconnects, and the GUIs close themselves for anyone who gets kicked or whose clan is disbanded.

All titles, materials, names and lore are in `clans.yml → gui`.

## Admin GUIs
- **`/pvp admin`:**
  - Event status (active ones and time until the next).
  - Start a random KOTH or stop it, and a list of **hills** (left click starts that hill, right click deletes it with confirmation).
  - Start a **Supply Drop** at a configured spot or *right here*, or stop it.
  - **Safe zones** and **Arenas** (left click teleports, right click deletes with confirmation), **Clans**, and **Reload YAML**.
- **`/clan admin`:** every clan, paginated. In a clan's menu, left click a member to make them leader and right click to kick (both confirmed, offline members included); you can also change any flag, open the clan chest, see the bank and disband the clan (confirmed).
- Every admin action checks `radiantpvp.admin` again when you click.

### Integration
- **Friendly/ally fire:** with `friendly-fire` off, members of the same clan can't hurt each other. Between **allies**, damage is blocked unless *both* clans turn `ally-fire` on. This covers melee, projectiles, crystals/TNT and harmful potions. In a **duel** it is ignored.
- **War:** killing a member of a clan that is your enemy (or that declared you its enemy) gives your clan `war.clan-points-per-kill` and you `war.player-points-per-kill` points.
- **Home:** `home.warmup` seconds; it is cancelled if you move, take damage or enter combat, and can't be used during a duel.
- **Clan stats:** kills/deaths between different clans and duel wins (once per clan per duel). The clan's ELO is the average of its members' ELO.
- **1.1.0 → 1.2.0 migration:** on startup, the `radiantpvp_clans` table gets the new columns (`ALTER TABLE ... ADD COLUMN`) without touching your data, and each clan keeps its friendly fire as the new flag. Old `data/clans.yml` files are read the same way.
- `/pvp stats [player]` shows the player's clan, and `/pvp top clans [elo|wins|kills]` shows the clan ranking.
- Clans are stored in the same database (`stats.db`, tables `radiantpvp_clans` and `radiantpvp_clan_members`) or in `data/clans.yml` with YAML. Writes are asynchronous on the stats thread.

## PlaceholderAPI
`%radiantpvp_kills%`, `deaths`, `kd`, `streak`, `best_streak`, `duel_wins`, `duel_losses`, `elo`, `points`,
`bounty`, `bounty_raw`, `combat`, `combat_time`, `in_duel`, `combo`, `hud`,
`clan`, `clan_tag`, `clan_role`, `clan_members`, `clan_max_members`, `clan_elo`, `clan_kills`, `clan_deaths`, `clan_kdr`,
`clan_wins`, `clan_rank`, `clan_level`, `clan_bank`, `clan_bank_raw`, `clan_chest_slots`, `clan_allies`, `clan_enemies`,
`clan_ally_list`, `clan_enemy_list`, `clan_war_kills`, `clan_war_points`, `clan_has_home`, `clan_ff`, `clan_flag_<flag>`
(e.g. `%radiantpvp_clan_flag_open-join%`). All of them are empty if the player has no clan.

## Changes
- **1.2.1:** fixes item duplication in duels: items can't be dropped, picked up or stored, and placed blocks, arrows and tridents are removed at the end. The previous inventory is also kept on disk, so a crash or leaving while dead no longer loses it.
- **1.2.0:** admin panels (`/pvp admin`, `/clan admin`), clan flags, alliances/rivalries with war points, clan home with a warmup, persistent shared chest, bank and upgrades (slots, chest, level), join requests, banner, new placeholders, safe SQLite/YAML migration, and missing YAML keys are added on update.
- **1.1.0:** clan system with GUIs (`clans.yml`), clan friendly fire in combat, clan in `/pvp stats`, `/pvp top clans`, clan placeholders.
- **1.0.0:** first version.

## How it works
- **Combat logout:** with `punishment: NPC`, a mannequin (villager by default) stays in the world with your armor and health for `lifetime`. If someone kills it, it drops your inventory, the killer gets the kill (and any bounty), and you join again with an empty inventory. Pending punishments survive restarts (`data/combatlog.yml`).
- **Safe zones:** while tagged, walking into a safe zone pushes you back with red particles. Ender pearls and chorus fruit into the zone are cancelled. PvP is disabled inside.
- **Duels:** your inventory, health, food, XP, effects, gamemode and position are saved and restored when the duel ends, or right away if you disconnect. A copy is kept in `data/duels/` meanwhile, so a crash doesn't lose it. During a duel you can't drop, pick up or store items, and the blocks, arrows and tridents left in the arena are removed when it ends. Lethal damage eliminates you without a real death (unless you hold a totem). Outsiders can't interfere. ELO only applies to 1v1 duels.
- **KOTH:** stay alone inside the zone for `capture-time`. When several players are inside it is contested and paused. Leaving or taking damage resets the capture (`reset-on-leave` / `reset-on-damage`).
- **Supply Drop:** the location and countdown are announced, a beam of particles marks the spot, and a locked chest lands. Stay within `unlock-radius` without taking damage for `unlock-time` and it opens with random loot.
- **Stats:** a single dedicated thread does all SQLite/YAML access. Data loads before join and saves every `save-interval` and on quit.

## Versioning and updates
- Current version: `1.2.1` (`pom.xml` → `plugin.yml`). The version is stored in `plugins/RadiantPvP/.last-version`, and when it changes the console prints `previous version -> new version`, or a first-install notice.
- `update-checker` in `config.yml` checks asynchronously against **GitHub** (`TTVPrivalo21/RadiantPvP`) or **Spigot**. With `spigot-resource-id: 0`, it looks the resource up by name on the `spigot-author-url` page. Network errors and 404s are ignored silently. With `notify-admins-on-join: true`, admins get a clickable notice when they join.

## Build
```bash
./build-local.sh          # Maven if installed; otherwise javac against ~/.m2 → target/RadiantPvP-<version>.jar
./validate-yaml.sh        # offline YAML validation (syntax, durations, kits, loot, MiniMessage, message keys)
```
The version is read from `pom.xml` and written into `plugin.yml` automatically (`${project.version}`).

## License
MIT — see `LICENSE`.
