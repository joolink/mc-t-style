package io.github.joonas.mcchallenge.wager;

import io.github.joonas.mcchallenge.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wetten auf Tagesstats (daily).
 * Syntax: /challenge wette <Wetter X> <kategorie> <Spieler Y> <Spieler Z> <diamond|emerald> <anzahl>
 * X wettet, dass Y bei <kategorie> mehr hat als Z. Einsatz (dias/emeralds) wird aus X's Truhe
 * entnommen und gefroren. Wertung am nächsten Tag, Gewinn geht an X (oder Einsatz zurück bei falsch).
 */
public class WagerManager {

    private final JavaPlugin plugin;
    private final DatabaseManager db;

    public WagerManager(JavaPlugin plugin, DatabaseManager db) {
        this.plugin = plugin;
        this.db = db;
    }

    /**
     * X wettet, dass Y bei <category> mehr hat als Z.
     * @param wagerer Spieler X (zahlt Einsatz aus seiner Truhe)
     * @param playerY erster verglichener Spieler
     * @param playerZ zweiter verglichener Spieler
     */
    public void createWager(Player wagerer, String playerY, String playerZ, String category, String currency, int amount) {
        OfflinePlayer y = Bukkit.getOfflinePlayer(playerY);
        OfflinePlayer z = Bukkit.getOfflinePlayer(playerZ);
        if (y == null || z == null) {
            wagerer.sendMessage("§cSpieler nicht gefunden!");
            return;
        }
        if (!currency.equalsIgnoreCase("diamond") && !currency.equalsIgnoreCase("emerald")) {
            wagerer.sendMessage("§cWährung muss diamond oder emerald sein!");
            return;
        }
        String cur = currency.toUpperCase().equals("DIAMOND") ? "DIAMOND" : "EMERALD";

        int balance = db.getChestTotal(wagerer.getUniqueId(), cur);
        if (balance < amount) {
            wagerer.sendMessage("§cNicht genug " + cur + " in deiner Truhe! (hast: " + balance + ")");
            return;
        }

        // Einsatz einfrieren
        db.setChestCurrent(wagerer.getUniqueId(), cur, balance - amount);

        if (amount < 1) {
            wagerer.sendMessage("§cMindesteinsatz ist 1!");
            return;
        }
        int wagerId = db.executeUpdateWithId(
            "INSERT INTO wagers (creator_uuid, player_a, player_b, category, currency, amount, created_at, accepted) VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
            wagerer.getUniqueId().toString(), playerY, playerZ, category.toLowerCase(), cur, amount, System.currentTimeMillis());

        // Einsatz SOFORT einfrieren (aus Truhe des Wettenden)
        // An: playerB (Z) muss annehmen → wir speichern pending und fragen Z
        Bukkit.broadcastMessage("§6💰 Wette von §e" + wagerer.getName() + "§7: Hat §e" + playerY +
                " §7mehr §b" + category + " §7als §e" + playerZ + "§7? Einsatz: §6" + amount + " " + cur);
        Player zPlayer = Bukkit.getPlayerExact(playerZ);
        if (zPlayer != null) {
            zPlayer.sendMessage("§e📨 Wette #" + wagerId + ": Akzeptieren mit §a/challenge wette accept " + wagerId);
        }
    }

    /**
     * Wette annehmen (nur der herausgeforderte Spieler Z / player_b).
     */
    public boolean acceptWager(Player accepter, int wagerId) {
        try (ResultSet rs = db.executeQuery("SELECT * FROM wagers WHERE id = ?", wagerId)) {
            if (rs != null && rs.next()) {
                String playerB = rs.getString("player_b");
                if (rs.getInt("resolved") == 1) {
                    accepter.sendMessage("§cWette bereits ausgewertet!");
                    return false;
                }
                if (!accepter.getName().equalsIgnoreCase(playerB)) {
                    accepter.sendMessage("§cNur " + playerB + " kann diese Wette annehmen! (du bist " + accepter.getName() + ")");
                    return false;
                }
                if (rs.getInt("accepted") == 1) {
                    accepter.sendMessage("§cWette bereits angenommen!");
                    return false;
                }
                db.executeUpdate("UPDATE wagers SET accepted = 1 WHERE id = ?", wagerId);
                Bukkit.broadcastMessage("§a✅ Wette #" + wagerId + " angenommen von " + accepter.getName() + "!");
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        accepter.sendMessage("§cWette nicht gefunden!");
        return false;
    }

    /**
     * Wertet alle offenen Wetten aus (wird täglich aufgerufen, z.B. beim Discord-Send).
     * Gibt Liste der Ergebnisse zurück für Discord.
     */
    public List<String> resolveWagers() {
        List<String> results = new ArrayList<>();
        String today = LocalDate.now().toString();
        String yesterday = LocalDate.now().minusDays(1).toString();

        try (ResultSet rs = db.executeQuery("SELECT * FROM wagers WHERE resolved = 0")) {
            while (rs != null && rs.next()) {
                int id = rs.getInt("id");
                String playerA = rs.getString("player_a");
                String playerB = rs.getString("player_b");
                String category = rs.getString("category");
                String currency = rs.getString("currency");
                int amount = rs.getInt("amount");
                String creatorUuid = rs.getString("creator_uuid");

                // Tageswerte (heute) holen – aus live_stats oder snapshot
                int valA = getDailyValue(UUID.fromString(getUuidByName(playerA)), category);
                int valB = getDailyValue(UUID.fromString(getUuidByName(playerB)), category);

                // Wette: Y > Z ? → Wetter (creator) gewinnt, sonst verliert er
                boolean yWins = valA > valB;
                String winner = yWins ? "Wette gewonnen (Y>Z)" : (valA == valB ? "unentschieden" : "Wette verloren (Z≥Y)");

                if (yWins) {
                    // Wetter bekommt Einsatz (verdoppelt? nein – einfach Einsatz zurück + Gewinn = 2x? Hier: Einsatz zurück + gleicher Betrag als Gewinn)
                    UUID crUuid = UUID.fromString(creatorUuid);
                    int current = db.getChestTotal(crUuid, currency);
                    db.setChestCurrent(crUuid, currency, current + amount * 2); // Einsatz zurück + Gewinn
                } else if (valA == valB) {
                    // Unentschieden: Einsatz zurück
                    UUID crUuid = UUID.fromString(creatorUuid);
                    int current = db.getChestTotal(crUuid, currency);
                    db.setChestCurrent(crUuid, currency, current + amount);
                }
                // Bei Verlust: Einsatz bleibt eingefroren (weg)

                db.executeUpdate("UPDATE wagers SET resolved = 1, winner = ?, resolved_at = ? WHERE id = ?",
                        winner, System.currentTimeMillis(), id);

                results.add("💰 " + playerA + " (" + valA + ") vs " + playerB + " (" + valB + ") " +
                        "auf " + category + " → **" + winner + "** (" + amount + " " + currency + ")");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return results;
    }

    private String getUuidByName(String name) {
        OfflinePlayer op = Bukkit.getOfflinePlayer(name);
        return op.getUniqueId().toString();
    }

    private int getDailyValue(UUID uuid, String category) {
        // Heutigen Wert aus live_stats (aktuell) holen
        return switch (category) {
            case "strecke" -> db.getLiveStat(uuid, "strecke");
            case "bloecke" -> db.getLiveStat(uuid, "bloecke");
            case "spielzeit" -> db.getLiveStat(uuid, "spielzeit");
            case "todes" -> db.getLiveStat(uuid, "todes");
            case "kills" -> db.getLiveStat(uuid, "kills");
            case "diamant" -> db.getChestTotal(uuid, "DIAMOND");
            case "smaragd" -> db.getChestTotal(uuid, "EMERALD");
            default -> db.getLiveStat(uuid, category);
        };
    }
}
