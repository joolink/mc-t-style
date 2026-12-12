package io.github.joonas.mcchallenge.commands;

import io.github.joonas.mcchallenge.chest.ChestManager;
import io.github.joonas.mcchallenge.config.ConfigManager;
import io.github.joonas.mcchallenge.dashboard.DashboardManager;
import io.github.joonas.mcchallenge.database.DatabaseManager;
import io.github.joonas.mcchallenge.discord.DiscordWebhook;
import io.github.joonas.mcchallenge.groups.GroupManager;
import io.github.joonas.mcchallenge.stats.StatsReader;
import io.github.joonas.mcchallenge.wager.WagerManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public class ChallengeCommand implements CommandExecutor {

    private final DatabaseManager db;
    private final GroupManager groupManager;
    private final ChestManager chestManager;
    private final DiscordWebhook discord;
    private final DashboardManager dashboard;
    private final WagerManager wagerManager;
    private final ConfigManager config;

    // Spieler-Commands (mctchallenge.player)
    private static final List<String> PLAYER_CMDS = List.of(
            "dashboard", "gruppe", "top", "truhe", "wette", "stats", "claimstatus");
    // Admin-Commands (OP)
    private static final List<String> ADMIN_CMDS = List.of(
            "start", "ende", "backup", "restore", "discord", "debug", "status");

    public ChallengeCommand(DatabaseManager db, GroupManager groupManager,
                            ChestManager chestManager, DiscordWebhook discord,
                            DashboardManager dashboard, WagerManager wagerManager,
                            ConfigManager config) {
        this.db = db;
        this.groupManager = groupManager;
        this.chestManager = chestManager;
        this.discord = discord;
        this.dashboard = dashboard;
        this.wagerManager = wagerManager;
        this.config = config;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cNur Spieler können diesen Befehl nutzen!");
            return true;
        }

        if (args.length == 0) {
            sendHelp(player);
            return true;
        }

        String sub = args[0].toLowerCase();
        boolean isAdmin = player.isOp() || player.hasPermission("mctchallenge.admin");

        // Permission-Check
        if (ADMIN_CMDS.contains(sub) && !isAdmin) {
            player.sendMessage("§cNur OPs dürfen /challenge " + sub + " nutzen!");
            return true;
        }
        if (!PLAYER_CMDS.contains(sub) && !ADMIN_CMDS.contains(sub)) {
            sendHelp(player);
            return true;
        }

        switch (sub) {
            case "start" -> handleStart(player);
            case "ende" -> handleEnde(player, args);
            case "backup" -> handleBackup(player);
            case "restore" -> handleRestore(player);
            case "status" -> handleStatus(player);
            case "stats" -> handleStats(player, args);
            case "top" -> handleTop(player, args);
            case "gruppe" -> handleGruppe(player, args);
            case "truhe" -> handleTruhe(player, args, isAdmin);
            case "discord" -> handleDiscord(player);
            case "dashboard" -> handleDashboard(player, args);
            case "wette" -> handleWette(player, args);
            case "debug" -> handleDebug(player, args);
            case "claimstatus" -> handleClaimStatus(player); // alias
            default -> sendHelp(player);
        }
        return true;
    }

    private void sendHelp(Player p) {
        boolean isAdmin = p.isOp() || p.hasPermission("mctchallenge.admin");
        p.sendMessage("§6=== McT-Challenge ===");
        p.sendMessage("§e/challenge dashboard [total|daily] §7– Dashboard ein/aus + Modus");
        p.sendMessage("§e/challenge top <kategorie> §7– Rangliste");
        p.sendMessage("§e/challenge stats [spieler] §7– Einzel-Stats");
        p.sendMessage("§e/challenge gruppe <erstellen|einladen|accept|deny|verlassen|info> §7– Gruppe");
        p.sendMessage("§e/challenge truhe claim §7– Truhe am Spawn claimen");
        p.sendMessage("§e/challenge truhe status §7– Truhen-Status");
        p.sendMessage("§e/challenge wette <du> <kat> <Y> <Z> <diamond|emerald> <anzahl> §7– Wette: Y>Z bei kat");
        if (isAdmin) {
            p.sendMessage("§c--- Admin ---");
            p.sendMessage("§e/challenge start");
            p.sendMessage("§e/challenge ende bestätigen");
            p.sendMessage("§e/challenge backup");
            p.sendMessage("§e/challenge restore");
            p.sendMessage("§e/challenge status");
            p.sendMessage("§e/challenge discord");
            p.sendMessage("§e/challenge debug <stat>");
        }
    }

    // ===== Admin =====

    private void handleStart(Player p) {
        if (db.isChallengeActive()) {
            p.sendMessage("§cChallenge läuft bereits!");
            return;
        }
        try {
            File backup = db.createBackup();
            p.sendMessage("§a📦 Backup erstellt: " + backup.getName());
            int resetCount = 0;
            for (Player pl : Bukkit.getOnlinePlayers()) {
                StatsReader.resetAllStats(pl);
                io.github.joonas.mcchallenge.stats.StatsTracker.resetAchievements(pl);
                db.markPlayerReset(pl.getUniqueId());
                resetCount++;
            }
            db.clearAllStats();
            db.setChallengeActive(true);
            db.setChallengeEnded(false);
            db.setChallengeStartTime(System.currentTimeMillis());
            db.setChallengeEndDate("2026-12-31");
            long fullTime = Bukkit.getWorlds().get(0).getFullTime();
            db.executeUpdate("INSERT OR REPLACE INTO challenge_state (key, value) VALUES ('start_fulltime', ?)",
                    String.valueOf(fullTime));
            Bukkit.broadcastMessage("§6🏆 §lDie McT-Challenge hat begonnen! §6Alle Stats bei 0. Viel Erfolg!");
        } catch (Exception e) {
            p.sendMessage("§cFehler: " + e.getMessage());
        }
    }

    private void handleEnde(Player p, String[] args) {
        if (args.length < 2 || !args[1].equalsIgnoreCase("bestätigen")) {
            p.sendMessage("§c⚠️ Bist du sicher? Schreib: §e/challenge ende bestätigen");
            return;
        }
        db.setChallengeEnded(true);
        db.setChallengeActive(false);
        Bukkit.broadcastMessage("§6🏁 §lDie McT-Challenge ist beendet! §6Hidden-Stats freigegeben.");
    }

    private void handleBackup(Player p) {
        try {
            File backup = db.createBackup();
            p.sendMessage("§a📦 Backup: " + backup.getName());
        } catch (Exception e) {
            p.sendMessage("§cFehler: " + e.getMessage());
        }
    }

    private void handleRestore(Player p) {
        File backup = db.getLatestBackup();
        if (backup == null) {
            p.sendMessage("§cKein Backup gefunden!");
            return;
        }
        try {
            db.restoreFromBackup(backup);
            p.sendMessage("§a✅ Wiederhergestellt: " + backup.getName());
        } catch (Exception e) {
            p.sendMessage("§cFehler: " + e.getMessage());
        }
    }

    private void handleStatus(Player p) {
        p.sendMessage("§6Challenge: aktiv=" + db.isChallengeActive() + " beendet=" + db.isChallengeEnded());
    }

    private void handleDiscord(Player p) {
        discord.sendDailyStats();
        p.sendMessage("§a📤 Stats an Discord gesendet!");
    }

    private void handleDebug(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage("§cUsage: /challenge debug <chest|kill|death|totem|breed|beacon|advancement|biome|creeper|strecke|spielzeit|block>");
            return;
        }
        String what = args[1].toLowerCase();
        UUID uuid = p.getUniqueId();
        switch (what) {
            case "chest" -> {
                db.setChestCurrent(uuid, "DIAMOND", db.getChestTotal(uuid, "DIAMOND") + 5);
                p.sendMessage("§a🔧 +5 Diamanten (gesamt: " + db.getChestTotal(uuid, "DIAMOND") + ")");
            }
            case "kill" -> { db.incrementStat(uuid, p.getName(), "monster_kills"); p.sendMessage("§a🔧 +1 Kill"); }
            case "death" -> { db.incrementStat(uuid, p.getName(), "deaths"); p.sendMessage("§a🔧 +1 Tod"); }
            case "totem" -> { db.incrementStat(uuid, p.getName(), "totems_used"); p.sendMessage("§a🔧 +1 Totem"); }
            case "breed" -> { db.incrementStat(uuid, p.getName(), "animals_bred"); p.sendMessage("§a🔧 +1 Tier"); }
            case "beacon" -> { db.incrementStat(uuid, p.getName(), "beacons_placed"); p.sendMessage("§a🔧 +1 Beacon"); }
            case "advancement" -> { db.addToStat(uuid, p.getName(), "advancement_points", 2); p.sendMessage("§a🔧 +2 Punkte"); }
            case "biome" -> { db.incrementStat(uuid, p.getName(), "biomes_visited"); p.sendMessage("§a🔧 +1 Biome"); }
            case "creeper" -> { db.incrementStat(uuid, p.getName(), "creeper_deaths"); p.sendMessage("§a🔧 +1 Creeper-Tod"); }
            case "strecke" -> p.sendMessage("§a🔧 Strecke: " + StatsReader.getDistanceWalked(p) + "m (lauf 10m!)");
            case "spielzeit" -> p.sendMessage("§a🔧 Spielzeit: " + formatTime(StatsReader.getPlaytimeSeconds(p)));
            case "block" -> p.sendMessage("§a🔧 Blöcke gesamt: " + StatsReader.getTotalBlocksMined(p) + " | Meist: " + StatsReader.getTopMinedBlock(p));
            default -> p.sendMessage("§cUnbekannt: " + what);
        }
        dashboard.update(p);
    }

    // ===== Spieler-Commands =====

    private void handleStats(Player p, String[] args) {
        Player target = args.length > 1 ? Bukkit.getPlayer(args[1]) : p;
        if (target == null) {
            p.sendMessage("§cSpieler nicht online!");
            return;
        }
        UUID uuid = target.getUniqueId();
        boolean showHidden = db.isChallengeEnded();
        p.sendMessage("§6=== Stats: " + target.getName() + " ===");
        p.sendMessage("§7🕐 " + formatTime(StatsReader.getPlaytimeSeconds(target)));
        p.sendMessage("§7⛏ " + StatsReader.getTotalBlocksMined(target) + " Blöcke (meist: " + StatsReader.getTopMinedBlock(target) + ")");
        p.sendMessage("§7👟 " + formatDistance(StatsReader.getDistanceWalked(target)));
        p.sendMessage("§7💀 " + StatsReader.getDeaths(target));
        p.sendMessage("§7🗺️ " + db.getStat(uuid, "biomes_visited") + " Biome");
        p.sendMessage("§7🔱 " + db.getStat(uuid, "beacons_placed") + " Beacons");
        p.sendMessage("§7🏆 " + db.getStat(uuid, "advancement_points") + " Punkte");
        p.sendMessage("§7🐄 " + db.getStat(uuid, "animals_bred") + " Tiere");
        p.sendMessage("§7💎 " + db.getChestTotal(uuid, "DIAMOND") + " | 🟩 " + db.getChestTotal(uuid, "EMERALD") + " | 🥚 " + db.getChestTotal(uuid, "DRAGON_EGG"));
        if (showHidden) {
            p.sendMessage("§8--- Hidden ---");
            p.sendMessage("§7⚔️ " + StatsReader.getMonsterKills(target) + " Kills | 💥 " + StatsReader.getPlayerKills(target) + " PvP | 🧨 " + db.getStat(uuid, "creeper_deaths") + " Creeper | 🛡️ " + db.getStat(uuid, "totems_used") + " Totems");
        }
    }

    private void handleTop(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage("§7Kategorien: spielzeit, bloecke, topblock, strecke, todes, kills, beacons, biome, tiere, punkte, diamant, smaragd, totems");
            return;
        }
        String kat = args[1].toLowerCase();
        boolean showHidden = db.isChallengeEnded();
        p.sendMessage("§6=== Top: " + kat + " ===");

        // Interne Stats (online)
        if (List.of("spielzeit", "bloecke", "strecke", "todes", "kills", "topblock").contains(kat)) {
            if (kat.equals("kills") && !showHidden) {
                p.sendMessage("§cHidden!");
                return;
            }
            List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
            Comparator<Player> comp = switch (kat) {
                case "spielzeit" -> Comparator.comparingInt(StatsReader::getPlaytimeSeconds).reversed();
                case "bloecke" -> Comparator.comparingInt(StatsReader::getTotalBlocksMined).reversed();
                case "strecke" -> Comparator.comparingInt(StatsReader::getDistanceWalked).reversed();
                case "todes" -> Comparator.comparingInt(StatsReader::getDeaths).reversed();
                case "kills" -> Comparator.comparingInt(StatsReader::getMonsterKills).reversed();
                case "topblock" -> Comparator.comparingInt(StatsReader::getTopMinedBlockCount).reversed();
                default -> Comparator.comparing(Player::getName);
            };
            players.sort(comp);
            int rank = 1;
            for (Player pl : players) {
                if (rank > 10) break;
                String val = switch (kat) {
                    case "spielzeit" -> formatTime(StatsReader.getPlaytimeSeconds(pl));
                    case "strecke" -> formatDistance(StatsReader.getDistanceWalked(pl));
                    case "topblock" -> StatsReader.getTopMinedBlock(pl) + " (" + StatsReader.getTopMinedBlockCount(pl) + "x)";
                    default -> String.valueOf(switch (kat) {
                        case "bloecke" -> StatsReader.getTotalBlocksMined(pl);
                        case "todes" -> StatsReader.getDeaths(pl);
                        case "kills" -> StatsReader.getMonsterKills(pl);
                        default -> 0;
                    });
                };
                p.sendMessage("§e" + rank + ". §f" + pl.getName() + " §7- §6" + val);
                rank++;
            }
            return;
        }

        // DB-Stats
        String sql = switch (kat) {
            case "beacons" -> "SELECT uuid, beacons_placed as val FROM player_stats ORDER BY val DESC LIMIT 10";
            case "biome" -> "SELECT uuid, biomes_visited as val FROM player_stats ORDER BY val DESC LIMIT 10";
            case "tiere" -> "SELECT uuid, animals_bred as val FROM player_stats ORDER BY val DESC LIMIT 10";
            case "punkte" -> "SELECT uuid, advancement_points as val FROM player_stats ORDER BY val DESC LIMIT 10";
            case "totems" -> showHidden ? "SELECT uuid, totems_used as val FROM player_stats ORDER BY val DESC LIMIT 10" : null;
            case "diamant" -> "SELECT uuid, amount as val FROM chest_current WHERE item_type='DIAMOND' AND amount > 0 ORDER BY val DESC LIMIT 10";
            case "smaragd" -> "SELECT uuid, amount as val FROM chest_current WHERE item_type='EMERALD' AND amount > 0 ORDER BY val DESC LIMIT 10";
            default -> null;
        };
        if (sql == null) {
            p.sendMessage("§cUnbekannt/hidden: " + kat);
            return;
        }
        try (var rs = db.executeQuery(sql)) {
            int rank = 1;
            while (rs != null && rs.next()) {
                UUID uuid = UUID.fromString(rs.getString("uuid"));
                String name = Bukkit.getOfflinePlayer(uuid).getName();
                if (name == null) name = uuid.toString().substring(0, 8);
                p.sendMessage("§e" + rank + ". §f" + name + " §7- §6" + rs.getLong("val"));
                rank++;
            }
        } catch (Exception e) {
            p.sendMessage("§cFehler: " + e.getMessage());
        }
    }

    private void handleGruppe(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage("§e/challenge gruppe erstellen <name> | einladen <spieler> | accept | deny | verlassen | info");
            return;
        }
        switch (args[1].toLowerCase()) {
            case "erstellen" -> {
                if (args.length < 3) { p.sendMessage("§cName fehlt!"); return; }
                groupManager.createGroup(p, args[2]);
            }
            case "einladen" -> {
                if (args.length < 3) { p.sendMessage("§cSpieler fehlt!"); return; }
                Player t = Bukkit.getPlayer(args[2]);
                if (t == null) { p.sendMessage("§cNicht online!"); return; }
                groupManager.invite(p, t);
            }
            case "accept" -> groupManager.acceptInvite(p);
            case "deny" -> groupManager.denyInvite(p);
            case "verlassen" -> groupManager.leave(p);
            case "info" -> groupManager.info(p);
        }
    }

    private void handleTruhe(Player p, String[] args, boolean isAdmin) {
        // Admin: /challenge truhe reset <spieler> → Claim entfernen
        if (args.length > 2 && args[1].equalsIgnoreCase("reset") && isAdmin) {
            Player target = Bukkit.getPlayer(args[2]);
            if (target == null) {
                p.sendMessage("§cSpieler nicht online!");
                return;
            }
            chestManager.resetClaim(target);
            p.sendMessage("§a✅ Truhe-Claim von " + target.getName() + " entfernt!");
            return;
        }
        if (args.length > 1 && args[1].equalsIgnoreCase("claim")) {
            chestManager.claimChest(p);
            return;
        }
        var loc = chestManager.getPlayerChest(p);
        if (loc != null) {
            p.sendMessage("§a📦 Deine Truhe: " + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
        } else {
            p.sendMessage("§eStelle dich vor eine freie Truhe am Spawn: §a/challenge truhe claim");
        }
    }

    private void handleDashboard(Player p, String[] args) {
        if (args.length > 1 && (args[1].equalsIgnoreCase("daily") || args[1].equalsIgnoreCase("total"))) {
            dashboard.setMode(p, args[1].toLowerCase());
            return;
        }
        boolean on = dashboard.toggle(p);
        p.sendMessage(on ? "§a📊 Dashboard AN (" + dashboard.getMode(p) + ")" : "§c📊 Dashboard AUS");
    }

    private void handleWette(Player p, String[] args) {
        // /challenge wette accept <id>
        if (args.length > 1 && args[1].equalsIgnoreCase("accept")) {
            try {
                int id = Integer.parseInt(args[2]);
                wagerManager.acceptWager(p, id);
            } catch (Exception e) {
                p.sendMessage("§cUsage: /challenge wette accept <id>");
            }
            return;
        }
        // /challenge wette <du> <kategorie> <Spieler Y> <Spieler Z> <diamond|emerald> <anzahl>
        if (args.length < 7) {
            p.sendMessage("§cUsage: /challenge wette <du> <kategorie> <Y> <Z> <diamond|emerald> <anzahl>");
            p.sendMessage("§7Beispiel: /challenge wette " + p.getName() + " strecke Viken_2004 JoonsPain diamond 3");
            p.sendMessage("§7= Du wettest, dass Viken_2004 mehr Strecke hat als JoonsPain (3 Diamanten Einsatz)");
            return;
        }
        try {
            int amount = Integer.parseInt(args[6]);
            wagerManager.createWager(p, args[3], args[4], args[2], args[5], amount);
        } catch (NumberFormatException e) {
            p.sendMessage("§cAnzahl muss eine Zahl sein!");
        }
    }

    private void handleClaimStatus(Player p) {
        var loc = chestManager.getPlayerChest(p);
        if (loc != null) {
            p.sendMessage("§a✅ Truhe: " + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ() +
                    " | 💎 " + db.getChestTotal(p.getUniqueId(), "DIAMOND") +
                    " | 🟩 " + db.getChestTotal(p.getUniqueId(), "EMERALD") +
                    " | 🥚 " + db.getChestTotal(p.getUniqueId(), "DRAGON_EGG"));
        } else {
            p.sendMessage("§cKeine Truhe! /challenge truhe claim am Spawn");
        }
    }

    private String formatTime(int seconds) {
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        int s = seconds % 60;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

    private String formatDistance(int meters) {
        if (meters >= 1000) return (meters / 1000) + " km";
        return meters + " m";
    }
}
