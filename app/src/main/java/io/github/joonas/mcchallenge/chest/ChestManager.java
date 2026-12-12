package io.github.joonas.mcchallenge.chest;

import io.github.joonas.mcchallenge.config.ConfigManager;
import io.github.joonas.mcchallenge.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Truhen-Claim-System:
 * - Spieler geht am Spawn zu einer freien Truhe und führt /challenge truhe claim aus (nur in Spawn-Area!)
 * - Die Truhe wird diesem Spieler zugewiesen (in DB + RAM)
 * - Nur der Besitzer kann die Truhe öffnen
 * - Truhe wird NICHT geleert – aktueller Inhalt wird als Stand gespeichert
 * - Alle Formen von Diamanten/Smaragden werden erkannt (Items + Blöcke, Blöcke = 9x)
 */
public class ChestManager implements Listener {

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    private final ConfigManager config;
    private final Map<UUID, Location> playerChests = new HashMap<>();
    private final Map<Location, UUID> chestOwners = new HashMap<>();

    public ChestManager(JavaPlugin plugin, DatabaseManager db, ConfigManager config) {
        this.plugin = plugin;
        this.db = db;
        this.config = config;
    }

    public void register() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        loadClaims();
    }

    private void loadClaims() {
        try (var rs = db.executeQuery("SELECT uuid, chest_x, chest_y, chest_z, world FROM chest_claims")) {
            while (rs != null && rs.next()) {
                UUID uuid = UUID.fromString(rs.getString("uuid"));
                Location loc = new Location(
                        plugin.getServer().getWorld(rs.getString("world")),
                        rs.getInt("chest_x"), rs.getInt("chest_y"), rs.getInt("chest_z"));
                playerChests.put(uuid, loc);
                chestOwners.put(loc, uuid);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Scannt alle geclaimten Truhen und aktualisiert chest_current in der DB.
     * Wichtig nach Server-Neustart, damit Diamanten etc. korrekt angezeigt werden.
     */
    public void rescanAllChests() {
        for (Map.Entry<UUID, Location> entry : playerChests.entrySet()) {
            UUID uuid = entry.getKey();
            Location loc = entry.getValue();
            Block block = loc.getBlock();
            if (block.getType() != Material.CHEST) continue;
            if (!(block.getState() instanceof Chest chest)) continue;

            // Nur reine Diamanten, Smaragde und Dracheneier (keine Blöcke, keine Rohstoffe)
            // Doppeltruhe: komplettes Inventory
            org.bukkit.inventory.Inventory fullInv = chest.getInventory();
            if (fullInv.getHolder() instanceof org.bukkit.block.DoubleChest dc) {
                fullInv = dc.getInventory();
            }
            int diamonds = 0, emeralds = 0, dragonEggs = 0;
            for (ItemStack item : fullInv.getContents()) {
                if (item == null) continue;
                String name = item.getType().name();
                int amount = item.getAmount();
                if (name.equals("DIAMOND")) {
                    diamonds += amount;
                } else if (name.equals("EMERALD")) {
                    emeralds += amount;
                } else if (name.equals("DRAGON_EGG")) {
                    dragonEggs += amount;
                }
            }
            db.setChestCurrent(uuid, "DIAMOND", diamonds);
            db.setChestCurrent(uuid, "EMERALD", emeralds);
            db.setChestCurrent(uuid, "DRAGON_EGG", dragonEggs);
        }
        plugin.getLogger().info("Alle Truhen rescannt (" + playerChests.size() + " Truhen)");
    }

    private boolean isInSpawnArea(Location loc) {
        World spawnWorld = plugin.getServer().getWorld(config.getSpawnWorld());
        if (spawnWorld == null || !loc.getWorld().equals(spawnWorld)) return false;
        double dx = loc.getX() - config.getSpawnX();
        double dz = loc.getZ() - config.getSpawnZ();
        double radius = config.getSpawnProtectionRadius();
        return Math.sqrt(dx * dx + dz * dz) <= radius;
    }

    /**
     * Claimt die Truhe, vor der der Spieler steht. NUR in der Spawn-Area erlaubt!
     */
    public boolean claimChest(Player player) {
        if (playerChests.containsKey(player.getUniqueId())) {
            Location existing = playerChests.get(player.getUniqueId());
            player.sendMessage("§cDu hast bereits eine Truhe geclaimt: " +
                    existing.getBlockX() + ", " + existing.getBlockY() + ", " + existing.getBlockZ());
            return false;
        }

        Block target = player.getTargetBlockExact(5);
        if (target == null || target.getType() != Material.CHEST) {
            player.sendMessage("§cDu musst auf eine Truhe schauen! (max 5 Blöcke entfernt)");
            return false;
        }

        Location chestLoc = target.getLocation();

        // NUR in Spawn-Area!
        if (!isInSpawnArea(chestLoc)) {
            player.sendMessage("§c🛡️ Truhen können nur in der Spawn-Area geclaimt werden!");
            return false;
        }

        if (chestOwners.containsKey(chestLoc)) {
            player.sendMessage("§cDiese Truhe ist bereits geclaimt!");
            return false;
        }

        db.executeUpdate(
            "INSERT OR REPLACE INTO chest_claims (uuid, chest_x, chest_y, chest_z, world) VALUES (?, ?, ?, ?, ?)",
            player.getUniqueId().toString(),
            chestLoc.getBlockX(), chestLoc.getBlockY(), chestLoc.getBlockZ(),
            chestLoc.getWorld().getName());

        playerChests.put(player.getUniqueId(), chestLoc);
        chestOwners.put(chestLoc, player.getUniqueId());

        // Spielerkopf: 1 Block nach hinten (vom Spieler weg, also entgegen Blickrichtung) + 2 hoch
        org.bukkit.block.BlockFace facing = player.getFacing();
        org.bukkit.block.BlockFace back = facing.getOppositeFace();
        Location headLoc = chestLoc.clone().add(back.getModX(), 2, back.getModZ());
        headLoc.getBlock().setType(Material.PLAYER_HEAD);
        if (headLoc.getBlock().getState() instanceof org.bukkit.block.Skull skull) {
            skull.setOwningPlayer(player);
            skull.setRotation(back); // Kopf dreht sich nach hinten (vom Spieler weg = guckt auf Truhe/Spieler)
            skull.update();
        }

        player.sendMessage("§a✅ Truhe geclaimt bei " + chestLoc.getBlockX() + ", " +
                chestLoc.getBlockY() + ", " + chestLoc.getBlockZ() + "!");
        player.sendMessage("§7Lege reine Diamanten, Smaragde oder Dracheneier hinein. Truhe wird nicht geleert!");
        return true;
    }

    public Location getPlayerChest(Player player) {
        return playerChests.get(player.getUniqueId());
    }

    /**
     * Admin: Entfernt den Truhe-Claim eines Spielers (Truhe wird wieder frei).
     */
    public void resetClaim(Player target) {
        UUID uuid = target.getUniqueId();
        Location loc = playerChests.remove(uuid);
        if (loc != null) {
            chestOwners.remove(loc);
            db.executeUpdate("DELETE FROM chest_claims WHERE uuid = ?", uuid.toString());
            // Kopf entfernen
            Location headLoc = loc.clone().add(0, 2, 0);
            if (headLoc.getBlock().getType() == Material.PLAYER_HEAD) {
                headLoc.getBlock().setType(Material.AIR);
            }
            target.sendMessage("§cDein Truhe-Claim wurde von einem Admin zurückgesetzt!");
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.CHEST) return;

        Player player = event.getPlayer();
        UUID owner = chestOwners.get(block.getLocation());
        // Nur der Besitzer (erster Claimer) darf öffnen – auch OPs nicht!
        if (owner != null && !owner.equals(player.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage("§c🔒 Diese Truhe gehört " +
                    (Bukkit.getOfflinePlayer(owner).getName() != null ? Bukkit.getOfflinePlayer(owner).getName() : "einem anderen Spieler") + "!");
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Inventory inv = event.getInventory();
        if (!(inv.getHolder() instanceof Chest chest)) return;

        Location chestLoc = playerChests.get(player.getUniqueId());
        if (chestLoc == null || !chestLoc.equals(chest.getLocation())) return;

        // Truheninhalt zählen – ALLE Formen von Diamanten/Smaragden
        // Blöcke zählen 9x (1 Block = 9 Items)
        // Nur reine Diamanten, Smaragde und Dracheneier (keine Blöcke, keine Rohstoffe)
        // Doppeltruhe: komplettes Inventory über Holder holen
        if (inv.getHolder() instanceof org.bukkit.block.DoubleChest) {
            inv = ((org.bukkit.block.DoubleChest) inv.getHolder()).getInventory();
        }
        int diamonds = 0, emeralds = 0, dragonEggs = 0;
        for (ItemStack item : inv.getContents()) {
            if (item == null) continue;
            String name = item.getType().name();
            int amount = item.getAmount();
            if (name.equals("DIAMOND")) {
                diamonds += amount;
            } else if (name.equals("EMERALD")) {
                emeralds += amount;
            } else if (name.equals("DRAGON_EGG")) {
                dragonEggs += amount;
            }
        }

        UUID uuid = player.getUniqueId();
        // Aktuellen Stand speichern (UPSERT) – Truhe wird NICHT geleert!
        db.setChestCurrent(uuid, "DIAMOND", diamonds);
        db.setChestCurrent(uuid, "EMERALD", emeralds);
        db.setChestCurrent(uuid, "DRAGON_EGG", dragonEggs);

        player.sendMessage("§7📦 Truhen-Stand: §b" + diamonds + " 💎  §a" + emeralds + " 🟩  §d" + dragonEggs + " 🥚");
        // Truhe bleibt offen für Handel – inv.clear() entfernt!
    }
}
