package io.github.joonas.mcchallenge.beacon;

import io.github.joonas.mcchallenge.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Beacon;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.ResultSet;
import java.util.UUID;

/**
 * Beacon-Tracking ohne periodischen Scan:
 * - BlockPlaceEvent (BEACON) → eintragen
 * - BlockBreakEvent (BEACON) → austragen
 * - EntityExplodeEvent → austragen (Sicherheit)
 * - Tier wird bei relevantem Block-Event in Radius 5 neu berechnet
 * - Wert pro Beacon = Tier² (1, 4, 9, 16 Punkte)
 */
public class BeaconManager implements Listener {

    private final JavaPlugin plugin;
    private final DatabaseManager db;

    public BeaconManager(JavaPlugin plugin, DatabaseManager db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void register() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onBeaconPlace(BlockPlaceEvent event) {
        if (event.isCancelled()) return;
        Block block = event.getBlock();
        if (block.getType() != Material.BEACON) return;

        Player p = event.getPlayer();
        Location loc = block.getLocation();
        db.executeUpdate(
            "INSERT INTO placed_beacons (owner_uuid, world, x, y, z, tier, placed_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
            p.getUniqueId().toString(), loc.getWorld().getName(),
            loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), 1, System.currentTimeMillis());

        // Tier sofort berechnen (Pyramide könnte schon existieren)
        int tier = updateTier(loc);
        plugin.getLogger().info("🔱 Beacon platziert von " + p.getName() + " bei " +
                loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ() + " → Tier " + tier + " (" + tier * tier + "P)");
    }

    @EventHandler
    public void onBeaconBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.BEACON) return;
        removeBeacon(block.getLocation());
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent event) {
        for (Block b : event.blockList()) {
            if (b.getType() == Material.BEACON) {
                removeBeacon(b.getLocation());
            }
        }
    }

    /**
     * Wird bei jedem BlockPlace/Break aufgerufen: wenn in Radius 5 ein getrackter Beacon ist → Tier neu berechnen.
     */
    @EventHandler
    public void onAnyBlockChange(BlockPlaceEvent event) {
        if (event.getBlock().getType() == Material.BEACON) return; // wird separat behandelt
        recalculateNearby(event.getBlock().getLocation());
    }

    @EventHandler
    public void onAnyBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getType() == Material.BEACON) return;
        recalculateNearby(event.getBlock().getLocation());
    }

    private void recalculateNearby(Location loc) {
        // Finde getrackte Beacons im Umkreis von 5 Blöcken
        try (ResultSet rs = db.executeQuery(
                "SELECT id, world, x, y, z FROM placed_beacons WHERE world = ?",
                loc.getWorld().getName())) {
            while (rs != null && rs.next()) {
                int bx = rs.getInt("x"), by = rs.getInt("y"), bz = rs.getInt("z");
                if (Math.abs(bx - loc.getBlockX()) <= 5 && Math.abs(by - loc.getBlockY()) <= 5 && Math.abs(bz - loc.getBlockZ()) <= 5) {
                    Location beaconLoc = new Location(loc.getWorld(), bx, by, bz);
                    updateTier(beaconLoc);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Berechnet das Tier anhand der Pyramide darunter (selbst scannen, da getTier() stale sein kann).
     * Stufe 4 = 9x9, Stufe 3 = 7x7, Stufe 2 = 5x5, Stufe 1 = 3x3 (Basis aus Edelmetall-Blöcken).
     */
    private int updateTier(Location beaconLoc) {
        Block block = beaconLoc.getBlock();
        if (block.getType() != Material.BEACON) {
            removeBeacon(beaconLoc);
            return 0;
        }
        int tier = calculateTier(beaconLoc);
        db.executeUpdate("UPDATE placed_beacons SET tier = ? WHERE world = ? AND x = ? AND y = ? AND z = ?",
                tier, beaconLoc.getWorld().getName(), beaconLoc.getBlockX(), beaconLoc.getBlockY(), beaconLoc.getBlockZ());
        plugin.getLogger().info("🔱 Beacon bei " + beaconLoc.getBlockX() + "," + beaconLoc.getBlockY() + "," + beaconLoc.getBlockZ() +
                " → Tier " + tier + " (" + tier * tier + "P)");
        return tier;
    }

    /**
     * Scannt die Pyramide unter dem Beacon: prüft 9x9, 7x7, 5x5, 3x3 Basis aus validen Blöcken.
     */
    private int calculateTier(Location beaconLoc) {
        int bx = beaconLoc.getBlockX();
        int by = beaconLoc.getBlockY();
        int bz = beaconLoc.getBlockZ();
        org.bukkit.World world = beaconLoc.getWorld();

        // Valide Pyramiden-Blöcke
        java.util.Set<Material> valid = java.util.Set.of(
                Material.IRON_BLOCK, Material.GOLD_BLOCK, Material.DIAMOND_BLOCK,
                Material.EMERALD_BLOCK, Material.NETHERITE_BLOCK);

        // Von groß nach klein prüfen: 9x9 (Tier 4), 7x7 (Tier 3), 5x5 (Tier 2), 3x3 (Tier 1)
        int[][] sizes = {{9, 4}, {7, 3}, {5, 2}, {3, 1}};
        for (int[] s : sizes) {
            int size = s[0];
            int tier = s[1];
            int half = size / 2;
            // Pyramide besteht aus Ebenen: 9x9, dann 7x7 eine Ebene höher, etc.
            // Vereinfachung: prüfe ob die entsprechende Ebene komplett aus validen Blöcken besteht
            boolean complete = true;
            for (int layer = 0; layer < tier && complete; layer++) {
                int layerSize = size - layer * 2;
                int y = by - 1 - layer;
                int lHalf = layerSize / 2;
                for (int dx = -lHalf; dx <= lHalf && complete; dx++) {
                    for (int dz = -lHalf; dz <= lHalf && complete; dz++) {
                        // Nur äußeren Ring prüfen (Innen ist egal für Vollständigkeit? nein - vanilla prüft voll)
                        Material m = world.getBlockAt(bx + dx, y, bz + dz).getType();
                        if (!valid.contains(m)) complete = false;
                    }
                }
            }
            if (complete) return tier;
        }
        return 1;
    }

    private void removeBeacon(Location loc) {
        db.executeUpdate("DELETE FROM placed_beacons WHERE world = ? AND x = ? AND y = ? AND z = ?",
                loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    /**
     * Beacon-Punkte eines Spielers = Summe der Tier² (1,4,9,16).
     */
    public int getBeaconPoints(UUID owner) {
        try (ResultSet rs = db.executeQuery(
                "SELECT SUM(tier * tier) as pts FROM placed_beacons WHERE owner_uuid = ?",
                owner.toString())) {
            if (rs != null && rs.next()) return rs.getInt("pts");
        } catch (Exception e) {
            e.printStackTrace();
        }
        return 0;
    }

    public int getBeaconCount(UUID owner) {
        try (ResultSet rs = db.executeQuery(
                "SELECT COUNT(*) as cnt FROM placed_beacons WHERE owner_uuid = ?", owner.toString())) {
            if (rs != null && rs.next()) return rs.getInt("cnt");
        } catch (Exception e) {
            e.printStackTrace();
        }
        return 0;
    }

    public int getMaxBeacons(UUID owner) {
        try (ResultSet rs = db.executeQuery(
                "SELECT COUNT(*) as cnt FROM placed_beacons WHERE owner_uuid = ? AND tier = 4", owner.toString())) {
            if (rs != null && rs.next()) return rs.getInt("cnt");
        } catch (Exception e) {
            e.printStackTrace();
        }
        return 0;
    }
}
