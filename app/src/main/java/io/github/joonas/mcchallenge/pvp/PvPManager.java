package io.github.joonas.mcchallenge.pvp;

import io.github.joonas.mcchallenge.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PvPManager implements Listener {

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    // Pattern: :"Ja, ich will [Spielername]"
    private static final Pattern CONSENT_PATTERN = Pattern.compile(":\"Ja, ich will ([\\w]+)\"");
    private static final long CONSENT_DURATION_MS = 10 * 60 * 1000; // 10 Minuten

    public PvPManager(JavaPlugin plugin, DatabaseManager db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void register() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onChat(org.bukkit.event.player.AsyncPlayerChatEvent event) {
        Player sender = event.getPlayer();
        Matcher m = CONSENT_PATTERN.matcher(event.getMessage());
        if (m.find()) {
            String targetName = m.group(1);
            Player target = Bukkit.getPlayerExact(targetName);
            if (target == null || target.equals(sender)) return;

            long expires = System.currentTimeMillis() + CONSENT_DURATION_MS;
            db.executeUpdate(
                "INSERT OR REPLACE INTO pvp_consents (uuid_a, uuid_b, expires_at) VALUES (?, ?, ?)",
                sender.getUniqueId().toString(), target.getUniqueId().toString(), expires);

            Bukkit.broadcastMessage("§e⚔️ " + sender.getName() + " und " + target.getName() +
                    " haben einvernehmlichen PvP-Kampf für 10 Minuten bestätigt!");
            event.setCancelled(true); // Nachricht nicht öffentlich
        }
    }

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof Player victim)) return;

        // Wenn einer der beiden OP ist → erlauben
        if (attacker.hasPermission("mctchallenge.bypass") || victim.hasPermission("mctchallenge.bypass")) return;

        // PvP standardmäßig deaktiviert außer Consent
        if (!hasConsent(attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
            attacker.sendMessage("§c⚔️ PvP ist nur einvernehmlich erlaubt! Schreib: :\"Ja, ich will [Name]\"");
        }
    }

    private boolean hasConsent(UUID a, UUID b) {
        long now = System.currentTimeMillis();
        // Beide Richtungen prüfen
        try (var rs = db.executeQuery(
                "SELECT expires_at FROM pvp_consents WHERE (uuid_a = ? AND uuid_b = ?) OR (uuid_a = ? AND uuid_b = ?)",
                a.toString(), b.toString(), b.toString(), a.toString())) {
            while (rs != null && rs.next()) {
                if (rs.getLong("expires_at") > now) return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }
}
