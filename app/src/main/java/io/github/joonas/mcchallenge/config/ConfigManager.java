package io.github.joonas.mcchallenge.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public class ConfigManager {

    private final JavaPlugin plugin;
    private FileConfiguration config;

    public ConfigManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.saveDefaultConfig();
        config = plugin.getConfig();
    }

    public int getSpawnProtectionRadius() {
        return config.getInt("spawn.protection-radius", 100);
    }

    public String getDiscordWebhookUrl() {
        return config.getString("discord.webhook-url", "");
    }

    public String getDiscordDailyTime() {
        return config.getString("discord.daily-time", "20:00");
    }

    public int getMaxGroupSize() {
        return config.getInt("challenge.max-group-size", 5);
    }

    public int getMinGroupSize() {
        return config.getInt("challenge.min-group-size", 2);
    }

    public String getSpawnWorld() {
        return config.getString("spawn.world", "world");
    }

    public int getSpawnX() {
        return config.getInt("spawn.x", 0);
    }

    public int getSpawnZ() {
        return config.getInt("spawn.z", 0);
    }
}
