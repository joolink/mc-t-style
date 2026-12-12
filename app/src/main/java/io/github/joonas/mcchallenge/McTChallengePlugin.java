package io.github.joonas.mcchallenge;

import io.github.joonas.mcchallenge.beacon.BeaconManager;
import io.github.joonas.mcchallenge.chest.ChestManager;
import io.github.joonas.mcchallenge.commands.ChallengeCommand;
import io.github.joonas.mcchallenge.commands.ChallengeTabCompleter;
import io.github.joonas.mcchallenge.config.ConfigManager;
import io.github.joonas.mcchallenge.dashboard.DashboardManager;
import io.github.joonas.mcchallenge.database.DatabaseManager;
import io.github.joonas.mcchallenge.discord.DiscordWebhook;
import io.github.joonas.mcchallenge.groups.GroupManager;
import io.github.joonas.mcchallenge.protection.SpawnProtection;
import io.github.joonas.mcchallenge.pvp.PvPManager;
import io.github.joonas.mcchallenge.stats.StatsTracker;
import io.github.joonas.mcchallenge.wager.WagerManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;

public final class McTChallengePlugin extends JavaPlugin implements Listener {

    private ConfigManager config;
    private DatabaseManager database;
    private GroupManager groupManager;
    private StatsTracker statsTracker;
    private ChestManager chestManager;
    private SpawnProtection spawnProtection;
    private PvPManager pvpManager;
    private DiscordWebhook discord;
    private DashboardManager dashboard;
    private WagerManager wagerManager;
    private BeaconManager beaconManager;

    @Override
    public void onEnable() {
        // Config laden
        config = new ConfigManager(this);
        config.load();

        // Datenbank
        database = new DatabaseManager(getDataFolder());
        try {
            database.connect();
            getLogger().info("SQLite Datenbank verbunden!");
        } catch (SQLException e) {
            getLogger().severe("Fehler bei Datenbank: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // Module initialisieren
        groupManager = new GroupManager(database, config.getMinGroupSize(), config.getMaxGroupSize());
        statsTracker = new StatsTracker(this, database);
        chestManager = new ChestManager(this, database, config);
        spawnProtection = new SpawnProtection(this, config);
        pvpManager = new PvPManager(this, database);
        discord = new DiscordWebhook(this, config, database);
        dashboard = new DashboardManager(this, database);
        wagerManager = new WagerManager(this, database);
        beaconManager = new BeaconManager(this, database);

        // Events registrieren
        getServer().getPluginManager().registerEvents(this, this);
        statsTracker.start();
        chestManager.register();
        spawnProtection.register();
        pvpManager.register();
        discord.start();
        dashboard.start();
        dashboard.setBeaconManager(beaconManager);
        beaconManager.register();

        // Nach dem Laden alle Truhen rescan (verzögert, damit Chunks geladen sind)
        getServer().getScheduler().runTaskLater(this, chestManager::rescanAllChests, 100L); // 5s nach Start

        // Command registrieren
        var cmd = getCommand("challenge");
        cmd.setExecutor(new ChallengeCommand(database, groupManager, chestManager, discord, dashboard, wagerManager, config));
        cmd.setTabCompleter(new ChallengeTabCompleter());

        getLogger().info("McTChallenge Plugin enabled! 🏆");
    }

    public WagerManager getWagerManager() {
        return wagerManager;
    }

    @Override
    public void onDisable() {
        if (statsTracker != null) statsTracker.stop();
        if (discord != null) discord.stop();
        if (dashboard != null) dashboard.stop();
        if (database != null) database.close();
        getLogger().info("McTChallenge Plugin disabled!");
    }

    public DashboardManager getDashboard() {
        return dashboard;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        player.sendMessage("§aHello, " + player.getName() + "! §7Willkommen zur McT-Challenge! 🏆");
        // Dashboard-Status aus DB laden
        if (dashboard != null) {
            dashboard.loadOnJoin(player);
        }
        // Hinweis aufs Dashboard (nur wenn nicht schon aktiv)
        if (dashboard != null && !dashboard.isEnabled(player)) {
            player.sendMessage("§e💡 Tipp: §7/challenge dashboard §eblendet dein Stats-Dashboard ein!");
        }
    }
}
