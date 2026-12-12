package io.github.joonas.mcchallenge.protection;

import io.github.joonas.mcchallenge.config.ConfigManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class SpawnProtection implements Listener {

    private final JavaPlugin plugin;
    private final ConfigManager config;

    public SpawnProtection(JavaPlugin plugin, ConfigManager config) {
        this.plugin = plugin;
        this.config = config;
    }

    public void register() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    private boolean isInSpawn(Location loc) {
        World spawnWorld = plugin.getServer().getWorld(config.getSpawnWorld());
        if (spawnWorld == null || !loc.getWorld().equals(spawnWorld)) return false;
        double dx = loc.getX() - config.getSpawnX();
        double dz = loc.getZ() - config.getSpawnZ();
        double radius = config.getSpawnProtectionRadius();
        return Math.sqrt(dx * dx + dz * dz) <= radius;
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getPlayer().hasPermission("mctchallenge.bypass")) return;
        if (isInSpawn(event.getBlock().getLocation())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§c🛡️ Spawn-Bereich ist geschützt!");
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event.getPlayer().hasPermission("mctchallenge.bypass")) return;
        if (isInSpawn(event.getBlock().getLocation())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§c🛡️ Spawn-Bereich ist geschützt!");
        }
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> isInSpawn(b.getLocation()));
    }
}
