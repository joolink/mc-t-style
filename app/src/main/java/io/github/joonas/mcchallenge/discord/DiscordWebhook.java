package io.github.joonas.mcchallenge.discord;

import io.github.joonas.mcchallenge.config.ConfigManager;
import io.github.joonas.mcchallenge.database.DatabaseManager;
import io.github.joonas.mcchallenge.stats.StatsReader;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DiscordWebhook {

    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final DatabaseManager db;
    private final HttpClient httpClient;
    private BukkitTask task;

    // Stat-Definitionen: key -> Label (einheitlich mit Dashboard/Top)
    private static final String[][] STATS = {
        {"bloecke", "⛏  Blöcke abgebaut"},
        {"spielzeit", "🕐  Spielzeit"},
        {"strecke", "👟  Strecke gelaufen"},
        {"todes", "💀  Tode"},
        {"kills", "⚔️  Monster-Kills"},
        {"beacons", "🔱  Beacons"},
        {"biome", "🗺️  Biome besucht"},
        {"tiere", "🐄  Tiere vermehrt"},
        {"totems", "🛡️  Totems verbraucht"},
        {"punkte", "🏆  Achievement-Punkte"},
        {"diamant", "💎  Diamanten (Truhe)"},
        {"smaragd", "🟩  Smaragde (Truhe)"},
        {"ei", "🥚  Dracheneier (Truhe)"},
    };

    public DiscordWebhook(JavaPlugin plugin, ConfigManager config, DatabaseManager db) {
        this.plugin = plugin;
        this.config = config;
        this.db = db;
        this.httpClient = HttpClient.newHttpClient();
    }

    public void start() {
        String timeStr = config.getDiscordDailyTime();
        String[] parts = timeStr.split(":");
        int hour = Integer.parseInt(parts[0]);
        int minute = Integer.parseInt(parts[1]);

        task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            LocalTime now = LocalTime.now();
            if (now.getHour() == hour && now.getMinute() == minute) {
                sendDailyStats();
            }
        }, 20L * 60L, 20L * 60L);

        plugin.getLogger().info("Discord Webhook Task gestartet (täglich um " + timeStr + ")");
    }

    public void stop() {
        if (task != null) task.cancel();
    }

    public void sendDailyStats() {
        String webhookUrl = config.getDiscordWebhookUrl();
        if (webhookUrl == null || webhookUrl.isEmpty()) {
            plugin.getLogger().warning("Discord Webhook URL nicht konfiguriert!");
            return;
        }

        String today = LocalDate.now().toString();
        String yesterday = LocalDate.now().minusDays(1).toString();

        // Alle relevanten Spieler sammeln (online + aus DB)
        Map<UUID, String> players = new HashMap<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            players.put(p.getUniqueId(), p.getName());
        }
        try (ResultSet rs = db.executeQuery("SELECT DISTINCT uuid FROM player_stats")) {
            while (rs != null && rs.next()) {
                UUID uuid = UUID.fromString(rs.getString("uuid"));
                if (!players.containsKey(uuid)) {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
                    players.put(uuid, op.getName() != null ? op.getName() : uuid.toString().substring(0, 8));
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        // Aktuelle Werte pro Spieler holen + Diff zum gestrigen Snapshot
        // Map: statKey -> (spielerName -> [total, diff])
        Map<String, Map<String, int[]>> totalData = new HashMap<>();
        Map<String, Map<String, int[]>> diffData = new HashMap<>();

        for (String[] statDef : STATS) {
            String key = statDef[0];
            totalData.put(key, new HashMap<>());
            diffData.put(key, new HashMap<>());
        }

        for (Map.Entry<UUID, String> entry : players.entrySet()) {
            UUID uuid = entry.getKey();
            String name = entry.getValue();
            Player online = Bukkit.getPlayer(uuid);
            Map<String, Integer> yesterdaySnap = db.getSnapshotForPlayer(yesterday, uuid);
            boolean hasYesterday = !yesterdaySnap.isEmpty();

            for (String[] statDef : STATS) {
                String key = statDef[0];
                int current = getCurrentValue(key, uuid, online);
                // Diff nur wenn Vortag-Snapshot existiert, sonst 0 (kein Diff verfügbar)
                int diff = hasYesterday ? current - yesterdaySnap.getOrDefault(key, 0) : 0;

                totalData.get(key).put(name, new int[]{current, 0});
                diffData.get(key).put(name, new int[]{diff, hasYesterday ? 1 : 0});
            }

            // Heutigen Snapshot speichern
            for (String[] statDef : STATS) {
                String key = statDef[0];
                int current = getCurrentValue(key, uuid, online);
                db.saveSnapshot(today, uuid, key, current);
            }
        }

        // Embed bauen: ein Abschnitt, Diff in Klammern neben Gesamtwert
        StringBuilder embed = new StringBuilder();
        embed.append("{\"embeds\":[{\"title\":\"🏆 McT-Challenge – Tagesstats\",\"description\":\"📅 ")
             .append(LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")))
             .append("  |  *(+X) = Zuwachs heute*\",\"color\":15844367,\"fields\":[");

        List<String> fields = new ArrayList<>();

        for (String[] statDef : STATS) {
            String key = statDef[0];
            String top = formatTopCombined(totalData.get(key), diffData.get(key), 5, key);
            if (!top.isEmpty()) {
                fields.add(createField(statDef[1], top, false));
            }
        }

        // Gruppen-Leaderboard (unten)
        fields.add(createField("**👥 GRUPPEN-Leaderboard**", "Summe aller Truhen-Mitglieder pro Gruppe", false));
        addGroupLeaderboard(fields, "DIAMOND", "💎 Diamanten");
        addGroupLeaderboard(fields, "EMERALD", "🟩 Smaragde");

        // Wetten-Ergebnisse
        try {
            var wagerResults = plugin.getServer().getPluginManager().getPlugin("McTChallenge") instanceof io.github.joonas.mcchallenge.McTChallengePlugin mc
                    ? mc.getWagerManager().resolveWagers() : List.<String>of();
            if (!wagerResults.isEmpty()) {
                fields.add(createField("**💰 WETTEN (heute ausgewertet)**", String.join("\n", wagerResults), false));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Wetten konnten nicht ausgewertet werden: " + e.getMessage());
        }

        embed.append(String.join(",", fields));
        embed.append("],\"footer\":{\"text\":\"McT-Challenge | " +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")) + "\"}}]}");

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(webhookUrl))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(embed.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 204 || response.statusCode() == 200) {
                plugin.getLogger().info("Discord Stats erfolgreich gesendet!");
            } else {
                plugin.getLogger().warning("Discord Webhook Fehler: " + response.statusCode() + " - " + response.body());
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Fehler beim Senden an Discord: " + e.getMessage());
        }
    }

    /**
     * Fügt Gruppen-Leaderboard für einen Truhen-Typ hinzu.
     */
    private void addGroupLeaderboard(List<String> fields, String itemType, String label) {
        StringBuilder sb = new StringBuilder();
        try (ResultSet rs = db.executeQuery(
                "SELECT g.name, SUM(cc.amount) as total FROM groups g " +
                "JOIN group_members gm ON g.id = gm.group_id " +
                "JOIN chest_current cc ON gm.player_uuid = cc.uuid AND cc.item_type = ? " +
                "GROUP BY g.id ORDER BY total DESC LIMIT 5", itemType)) {
            int rank = 1;
            while (rs != null && rs.next() && rank <= 5) {
                sb.append("`").append(rank).append(".` **").append(rs.getString("name"))
                  .append("** — ").append(rs.getLong("total")).append("\n");
                rank++;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        String value = sb.toString().trim();
        fields.add(createField(label, value.isEmpty() ? "_(keine Gruppen)_" : value, false));
    }

    /**
     * Holt den aktuellen Wert einer Stat für einen Spieler.
     * Online: interne Stats live. Offline: aus live_stats Cache (zuletzt gespiegelt).
     */
    private int getCurrentValue(String key, UUID uuid, Player online) {
        // Interne Stats: online = live, offline = aus live_stats Cache
        switch (key) {
            case "bloecke":
                return online != null ? StatsReader.getTotalBlocksMined(online) : db.getLiveStat(uuid, "bloecke");
            case "spielzeit":
                return online != null ? StatsReader.getPlaytimeSeconds(online) : db.getLiveStat(uuid, "spielzeit");
            case "strecke":
                return online != null ? StatsReader.getDistanceWalked(online) : db.getLiveStat(uuid, "strecke");
            case "todes":
                return online != null ? StatsReader.getDeaths(online) : db.getLiveStat(uuid, "todes");
            case "kills":
                return online != null ? StatsReader.getMonsterKills(online) : db.getLiveStat(uuid, "kills");
        }
        // DB Stats (immer verfügbar)
        switch (key) {
            case "beacons": return db.getStat(uuid, "beacons_placed");
            case "biome": return db.getStat(uuid, "biomes_visited");
            case "tiere": return db.getStat(uuid, "animals_bred");
            case "totems": return db.getStat(uuid, "totems_used");
            case "punkte": return db.getStat(uuid, "advancement_points");
            case "diamant": return db.getChestTotal(uuid, "DIAMOND");
            case "smaragd": return db.getChestTotal(uuid, "EMERALD");
            case "ei": return db.getChestTotal(uuid, "DRAGON_EGG");
        }
        return 0;
    }

    /**
     * Formatiert Top N: "1. Name — **Gesamt** (+Diff)" – Diff in Klammern daneben.
     */
    private String formatTopCombined(Map<String, int[]> total, Map<String, int[]> diff, int limit, String key) {
        List<Map.Entry<String, int[]>> sorted = new ArrayList<>(total.entrySet());
        sorted.sort((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]));

        StringBuilder sb = new StringBuilder();
        int rank = 1;
        for (Map.Entry<String, int[]> e : sorted) {
            if (rank > limit) break;
            int val = e.getValue()[0];
            if (val <= 0 && !key.equals("bauwerk") && !key.equals("todes")) continue;

            String valStr = switch (key) {
                case "spielzeit" -> formatTime(val);
                case "strecke" -> val >= 1000 ? (val / 1000) + " km" : val + " m";
                default -> String.valueOf(val);
            };

            // Diff in Klammern
            String diffStr = "";
            int[] diffEntry = diff.get(e.getKey());
            if (diffEntry != null && diffEntry.length > 1 && diffEntry[1] == 1) {
                int d = diffEntry[0];
                if (d != 0) {
                    String dStr = switch (key) {
                        case "spielzeit" -> formatTime(Math.abs(d));
                        case "strecke" -> Math.abs(d) >= 1000 ? (Math.abs(d) / 1000) + " km" : Math.abs(d) + " m";
                        default -> String.valueOf(Math.abs(d));
                    };
                    diffStr = d > 0 ? " (🟢 +" + dStr + ")" : " (🔴 -" + dStr + ")";
                }
            }

            sb.append("`").append(rank).append(".` ").append(e.getKey())
              .append(" — **").append(valStr).append("**").append(diffStr).append("\n");
            rank++;
        }
        return sb.toString().trim();
    }

    private String createField(String name, String value, boolean inline) {
        // Discord braucht mindestens 1 Zeichen im value – Leerzeichen statt \u200b
        String v = value.isEmpty() ? " " : value;
        return "{\"name\":\"" + escape(name) + "\",\"value\":\"" + escape(v) + "\",\"inline\":" + inline + "}";
    }

    private String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private String formatTime(int seconds) {
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        return h > 0 ? h + "h " + m + "m" : m + "m";
    }
}
