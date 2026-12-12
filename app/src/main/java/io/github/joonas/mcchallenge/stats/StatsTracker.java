package io.github.joonas.mcchallenge.stats;

import io.github.joonas.mcchallenge.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.block.Biome;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracked nur noch Spezial-Stats, die NICHT in den internen Minecraft-Stats verfügbar sind:
 * - Totems verbraucht
 * - Tiere vermehrt
 * - Beacons platziert
 * - Höchstes Bauwerk (Y-Level)
 * - Creeper-Tode (spezifisch)
 * - Chunks erkundet
 * - Welten besucht
 *
 * Alles andere (Spielzeit, Tode, Kills, Blöcke) kommt aus StatsReader (interne Stats).
 */
public class StatsTracker implements Listener {

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    private final Map<UUID, Set<String>> biomesVisited = new ConcurrentHashMap<>();
    private BukkitTask liveCacheTask;

    public StatsTracker(JavaPlugin plugin, DatabaseManager db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

        // Live-Cache: alle 20 Sekunden interne Stats aller online Spieler in DB spiegeln
        // Damit sind die Werte auch für offline Spieler / Discord-Abfragen verfügbar
        liveCacheTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateLiveCache, 20L * 20L, 20L * 20L);
    }

    public void stop() {
        if (liveCacheTask != null) liveCacheTask.cancel();
        // Beim Stop nochmal final aktualisieren
        updateLiveCache();
    }

    /**
     * Spiegelt alle internen Stats aller online Spieler in die live_stats Tabelle (alle 20s).
     * Inkl. meist abgebautem Block (aus Spielerstatistik MINE_BLOCK pro Material).
     */
    private void updateLiveCache() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID uuid = p.getUniqueId();
            db.setLiveStat(uuid, "bloecke", StatsReader.getTotalBlocksMined(p));
            db.setLiveStat(uuid, "spielzeit", StatsReader.getPlaytimeSeconds(p));
            db.setLiveStat(uuid, "strecke", StatsReader.getDistanceWalked(p));
            db.setLiveStat(uuid, "todes", StatsReader.getDeaths(p));
            db.setLiveStat(uuid, "kills", StatsReader.getMonsterKills(p));
            db.setLiveStat(uuid, "player_kills", StatsReader.getPlayerKills(p));
            // Meist abgebauter Block (Quelle: interne Spielerstatistik)
            String topBlock = StatsReader.getTopMinedBlock(p);
            int topCount = StatsReader.getTopMinedBlockCount(p);
            db.setLiveStat(uuid, "top_block_count", topCount);
            db.setLiveStat(uuid, "top_block", topBlock.hashCode()); // Name als int-Hash nicht gut – besser String-Tabelle
        }
        // Top-Block-Namen separat speichern (String geht nicht in live_stats value INTEGER)
        for (Player p : Bukkit.getOnlinePlayers()) {
            db.setLiveStatText(p.getUniqueId(), "top_block_name", StatsReader.getTopMinedBlock(p));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Beim Quit final in Live-Cache speichern
        Player p = event.getPlayer();
        UUID uuid = p.getUniqueId();
        db.setLiveStat(uuid, "bloecke", StatsReader.getTotalBlocksMined(p));
        db.setLiveStat(uuid, "spielzeit", StatsReader.getPlaytimeSeconds(p));
        db.setLiveStat(uuid, "strecke", StatsReader.getDistanceWalked(p));
        db.setLiveStat(uuid, "todes", StatsReader.getDeaths(p));
        db.setLiveStat(uuid, "kills", StatsReader.getMonsterKills(p));
        db.setLiveStat(uuid, "player_kills", StatsReader.getPlayerKills(p));
        db.setLiveStat(uuid, "top_block_count", StatsReader.getTopMinedBlockCount(p));
        db.setLiveStatText(uuid, "top_block_name", StatsReader.getTopMinedBlock(p));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        db.initPlayer(p.getUniqueId(), p.getName());
        // Wenn Challenge aktiv und Spieler noch nicht resettet → interne Stats auf 0 setzen
        if (db.isChallengeActive() && !db.isPlayerReset(p.getUniqueId())) {
            StatsReader.resetAllStats(p);
            resetAchievements(p);
            db.markPlayerReset(p.getUniqueId());
            p.sendMessage("§e🏆 Challenge aktiv – deine Stats wurden auf 0 zurückgesetzt!");
        }
        // Aktuelles Biome beim Join registrieren
        Biome biome = p.getLocation().getBlock().getBiome();
        Set<String> biomes = biomesVisited.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>());
        biomes.add(biome.getKey().getKey());
        db.setStat(p.getUniqueId(), p.getName(), "biomes_visited", biomes.size());
    }

    /**
     * Resettet alle Achievements eines Spielers (revoked alle Kriterien).
     */
    public static void resetAchievements(Player p) {
        Bukkit.getServer().advancementIterator().forEachRemaining(adv -> {
            AdvancementProgress progress = p.getAdvancementProgress(adv);
            for (String criterion : progress.getAwardedCriteria()) {
                progress.revokeCriteria(criterion);
            }
        });
    }

    /**
     * Echter Anzeigename eines Advancements (z.B. "Sweet Dreams" statt "sleep_in_bed").
     * Nutzt Paper's displayName() Component falls verfügbar, sonst Key-Formatierung.
     */
    private String getAdvancementDisplayName(Advancement adv, NamespacedKey key) {
        try {
            // Paper 26.x: Advancement hat displayName() als Component
            var method = adv.getClass().getMethod("displayName");
            Object comp = method.invoke(adv);
            if (comp != null) {
                String plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(
                        (net.kyori.adventure.text.Component) comp);
                if (!plain.isEmpty() && !plain.equals(key.getKey())) return plain;
            }
        } catch (Exception ignored) {
        }
        // Immer Key-Format: "recipes -> misc -> red dye from poppy"
        return key.getKey().replace("/", " -> ").replace("_", " ");
    }

    /**
     * Punkte pro Advancement-Tab: story/husbandry = 1P, adventure = 2P, nether = 2P, end = 3P.
     * Loggt im Chat: "[HH:mm] NAME Kategorie +XP"
     */
    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        Player p = event.getPlayer();
        NamespacedKey key = event.getAdvancement().getKey();
        String path = key.getKey();

        String category;
        int points;
        if (path.startsWith("end/")) {
            category = "End";
            points = 3;
        } else if (path.startsWith("nether/")) {
            category = "Nether";
            points = 2;
        } else if (path.startsWith("adventure/")) {
            category = "Adventure";
            points = 2;
        } else if (path.startsWith("husbandry/")) {
            category = "Husbandry";
            points = 1;
        } else {
            category = "Story";
            points = 1;
        }

        db.addToStat(p.getUniqueId(), p.getName(), "advancement_points", points);
        db.executeUpdate(
            "INSERT OR IGNORE INTO achievements (uuid, advancement_key, points, unlocked_at) VALUES (?, ?, ?, ?)",
            p.getUniqueId().toString(), key.toString(), points, System.currentTimeMillis());

        // Chat-Log: [HH:mm] Achievement-Anzeigename (Kategorie) +XP
        String advName = getAdvancementDisplayName(event.getAdvancement(), key);
        String time = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        p.sendMessage("§6🏆 [" + time + "] §f" + advName + " §7(" + category + ") §a+" + points + "P");
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event.isCancelled()) return;
        Player p = event.getPlayer();
        // platzierte Blöcke zählen (nur Einzelspieler)
        db.incrementStat(p.getUniqueId(), p.getName(), "blocks_placed");
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        // Creeper-Tod des Spielers tracken
        if (event.getEntity() instanceof Player victim) {
            if (event.getEntity().getLastDamageCause() instanceof org.bukkit.event.entity.EntityDamageByEntityEvent dmg
                    && dmg.getDamager() instanceof org.bukkit.entity.Creeper) {
                db.incrementStat(victim.getUniqueId(), victim.getName(), "creeper_deaths");
            }
            return;
        }
        // Getötete Entitäten: Tiere vs Monster unterscheiden (nur Einzelspieler, Killer = Spieler)
        Player killer = event.getEntity().getKiller();
        if (killer != null) {
            if (event.getEntity() instanceof org.bukkit.entity.Animals || event.getEntity() instanceof org.bukkit.entity.WaterMob) {
                db.incrementStat(killer.getUniqueId(), killer.getName(), "animal_kills");
            }
        }
    }

    @EventHandler
    public void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player p) {
            db.incrementStat(p.getUniqueId(), p.getName(), "animals_bred");
        }
    }

    @EventHandler
    public void onResurrect(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player p) {
            db.incrementStat(p.getUniqueId(), p.getName(), "totems_used");
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Player p = event.getPlayer();
        // Biome tracken (Entdecker) – nur bei Biome-Wechsel speichern
        Biome biome = event.getTo().getBlock().getBiome();
        String biomeKey = biome.getKey().getKey();
        Set<String> biomes = biomesVisited.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>());
        if (biomes.add(biomeKey)) {
            db.setStat(p.getUniqueId(), p.getName(), "biomes_visited", biomes.size());
        }
        // Weltenbummler = gelaufene Strecke → interne Stat (WALK_ONE_CM + SPRINT_ONE_CM)
        // wird on-demand über StatsReader.getDistanceWalked() ausgelesen, nicht gespeichert
    }
}
