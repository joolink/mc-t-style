package io.github.joonas.mcchallenge.dashboard;

import io.github.joonas.mcchallenge.database.DatabaseManager;
import io.github.joonas.mcchallenge.stats.StatsReader;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Ingame-Dashboard als Scoreboard-Sidebar.
 * - Toggle per /challenge dashboard
 * - Modus: total (default) oder daily – umschaltbar per /challenge dashboard daily|total
 * - Erste Zeile: "Tag X von Y" (Y = Tage bis Challenge-Ende, default 31.12.2026)
 * - Zustand persistent in DB.
 */
public class DashboardManager {

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    private final Set<UUID> enabled = new HashSet<>();
    private final Map<UUID, String> mode = new HashMap<>(); // "total" oder "daily"
    private BukkitTask updateTask;

    public DashboardManager(JavaPlugin plugin, DatabaseManager db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void start() {
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAll, 40L, 40L);
    }

    public void stop() {
        if (updateTask != null) updateTask.cancel();
        for (UUID uuid : enabled) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
        enabled.clear();
    }

    public boolean toggle(Player p) {
        UUID uuid = p.getUniqueId();
        boolean nowEnabled;
        if (enabled.contains(uuid)) {
            enabled.remove(uuid);
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            p.sendMessage("§c📊 Dashboard ausgeschaltet");
            nowEnabled = false;
        } else {
            enabled.add(uuid);
            mode.putIfAbsent(uuid, "total"); // default: total
            p.sendMessage("§a📊 Dashboard eingeschaltet (§e/challenge dashboard daily §afür Tageswerte)");
            update(p);
            nowEnabled = true;
        }
        db.setDashboardEnabled(uuid, nowEnabled);
        return nowEnabled;
    }

    public void setMode(Player p, String m) {
        if (!enabled.contains(p.getUniqueId())) {
            enabled.add(p.getUniqueId());
            db.setDashboardEnabled(p.getUniqueId(), true);
        }
        mode.put(p.getUniqueId(), m);
        db.setDashboardMode(p.getUniqueId(), m);
        p.sendMessage("§a📊 Dashboard-Modus: §e" + m.toUpperCase());
        update(p);
    }

    public String getMode(Player p) {
        return mode.getOrDefault(p.getUniqueId(), "total");
    }

    public void loadOnJoin(Player p) {
        UUID uuid = p.getUniqueId();
        if (db.isDashboardEnabled(uuid)) {
            enabled.add(uuid);
            mode.put(uuid, db.getDashboardMode(uuid));
            update(p);
        }
    }

    public boolean isEnabled(Player p) {
        return enabled.contains(p.getUniqueId());
    }

    private void updateAll() {
        for (UUID uuid : enabled) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) update(p);
        }
    }

    public void update(Player p) {
        if (!enabled.contains(p.getUniqueId())) return;
        boolean showHidden = db.isChallengeEnded();
        UUID uuid = p.getUniqueId();
        String m = mode.getOrDefault(uuid, "total");
        boolean daily = m.equals("daily");
        if (beaconManager != null) {
            beaconPoints = beaconManager.getBeaconPoints(uuid);
            beaconCount = beaconManager.getBeaconCount(uuid);
            maxBeacons = beaconManager.getMaxBeacons(uuid);
        }

        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective("dashboard", Criteria.DUMMY, "§6§lT-Style Dashboard");
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);

        int line = 15;
        // Zeile 1: Realtime-Tag, Zeile 2: Ingame-Tag (Modus weg – steht in Titel-Zeile nicht mehr)
        obj.getScore(getDayLine()).setScore(line--);
        obj.getScore(getIngameDayLine(p)).setScore(line--);

        if (daily) {
            // Daily = Live-Werte seit heute 00:00 (heute - gestern Snapshot; wenn kein Vortag: volle Live-Werte)
            String yesterday = LocalDate.now().minusDays(1).toString();
            var snap = db.getSnapshotForPlayer(yesterday, uuid);
            boolean hasYesterday = !snap.isEmpty();
            obj.getScore("§e§lHeute (" + m + ")").setScore(line--);
            int sp = StatsReader.getPlaytimeSeconds(p);
            int bl = StatsReader.getTotalBlocksMined(p);
            int bp = db.getStat(uuid, "blocks_placed");
            int st = StatsReader.getDistanceWalked(p);
            int td = StatsReader.getDeaths(p);
            int kills = StatsReader.getMonsterKills(p) + db.getStat(uuid, "animal_kills") + StatsReader.getPlayerKills(p);
            obj.getScore("§7Zeit: §e" + formatTime(hasYesterday ? Math.max(0, sp - snap.getOrDefault("spielzeit", 0)) : sp)).setScore(line--);
            obj.getScore("§7Abgebaut: §e" + (hasYesterday ? Math.max(0, bl - snap.getOrDefault("bloecke", 0)) : bl)).setScore(line--);
            obj.getScore("§7Platziert: §e" + bp).setScore(line--);
            obj.getScore("§7Strecke: §e" + formatDistance(hasYesterday ? Math.max(0, st - snap.getOrDefault("strecke", 0)) : st)).setScore(line--);
            obj.getScore("§7Tode: §e" + (hasYesterday ? Math.max(0, td - snap.getOrDefault("todes", 0)) : td)).setScore(line--);
            obj.getScore("§7Kills: §e" + kills).setScore(line--);
        } else {
            // Total = Live-Werte gesamt
            obj.getScore("§e§lGesamt (" + m + ")").setScore(line--);
            obj.getScore("§7Zeit: §e" + formatTime(StatsReader.getPlaytimeSeconds(p))).setScore(line--);
            obj.getScore("§7Abgebaut: §e" + StatsReader.getTotalBlocksMined(p)).setScore(line--);
            obj.getScore("§7Platziert: §e" + db.getStat(uuid, "blocks_placed")).setScore(line--);
            obj.getScore("§7Strecke: §e" + formatDistance(StatsReader.getDistanceWalked(p))).setScore(line--);
            obj.getScore("§7Tode: §e" + StatsReader.getDeaths(p)).setScore(line--);
            int kills = StatsReader.getMonsterKills(p) + db.getStat(uuid, "animal_kills") + StatsReader.getPlayerKills(p);
            obj.getScore("§7Kills: §e" + kills).setScore(line--);
        }

        // Meist abgebauter Block (aus Live-Cache / interner Stat)
        String topBlock = db.getLiveStatText(uuid, "top_block_name");
        int topCount = db.getLiveStat(uuid, "top_block_count");
        if (topBlock.isEmpty() && p.isOnline()) topBlock = StatsReader.getTopMinedBlock(p);
        if (topCount == 0 && p.isOnline()) topCount = StatsReader.getTopMinedBlockCount(p);
        if (!topBlock.isEmpty() && topBlock.equals("NONE")) topBlock = "—";
        obj.getScore("§7⛏ Meist: §e" + topBlock + " §7(" + topCount + "x)").setScore(line--);

        obj.getScore("§7Tode: §c" + StatsReader.getDeaths(p)).setScore(line--);
        obj.getScore("§7Biome: §a" + db.getStat(uuid, "biomes_visited")).setScore(line--);
        obj.getScore("§7Beacons: §b" + beaconPoints + "P (" + beaconCount + "x, max " + maxBeacons + ")").setScore(line--);
        obj.getScore("§7Punkte: §6" + db.getStat(uuid, "advancement_points")).setScore(line--);
        obj.getScore("§7Tiere gezüchtet: §a" + db.getStat(uuid, "animals_bred")).setScore(line--);
        obj.getScore("§7Totems: §6" + db.getStat(uuid, "totems_used")).setScore(line--);
        line--;
        // Truhe: bei total = Gruppen-Summe, sonst eigene Werte
        int dias, emeralds, eggs;
        if (!daily) {
            Integer groupId = getGroupId(uuid);
            if (groupId != null) {
                dias = groupChestSum(groupId, "DIAMOND");
                emeralds = groupChestSum(groupId, "EMERALD");
                eggs = groupChestSum(groupId, "DRAGON_EGG");
                obj.getScore("§b§lTruhe (Gruppe)").setScore(line--);
            } else {
                dias = db.getChestTotal(uuid, "DIAMOND");
                emeralds = db.getChestTotal(uuid, "EMERALD");
                eggs = db.getChestTotal(uuid, "DRAGON_EGG");
                obj.getScore("§b§lTruhe").setScore(line--);
            }
        } else {
            dias = db.getChestTotal(uuid, "DIAMOND");
            emeralds = db.getChestTotal(uuid, "EMERALD");
            eggs = db.getChestTotal(uuid, "DRAGON_EGG");
            obj.getScore("§b§lTruhe").setScore(line--);
        }
        obj.getScore("§7Dia: §b" + dias).setScore(line--);
        obj.getScore("§7Smaragd: §a" + emeralds).setScore(line--);
        obj.getScore("§7Ei: §d" + eggs).setScore(line--);

        if (showHidden) {
            line--;
            obj.getScore("§8§lHidden").setScore(line--);
            obj.getScore("§7Monster-Kills: §c" + StatsReader.getMonsterKills(p)).setScore(line--);
            obj.getScore("§7Spieler-Kills: §c" + StatsReader.getPlayerKills(p)).setScore(line--);
            obj.getScore("§7Creeper-Tode: §c" + db.getStat(uuid, "creeper_deaths")).setScore(line--);
        }

        p.setScoreboard(board);
    }

    private Integer getGroupId(UUID uuid) {
        try (var rs = db.executeQuery("SELECT group_id FROM group_members WHERE player_uuid = ?", uuid.toString())) {
            if (rs != null && rs.next()) return rs.getInt("group_id");
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    private int groupChestSum(int groupId, String itemType) {
        int sum = 0;
        try (var rs = db.executeQuery(
                "SELECT player_uuid FROM group_members WHERE group_id = ?", groupId)) {
            while (rs != null && rs.next()) {
                sum += db.getChestTotal(UUID.fromString(rs.getString("player_uuid")), itemType);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return sum;
    }

    private int beaconPoints;
    private int beaconCount;
    private int maxBeacons;

    public void setBeaconManager(io.github.joonas.mcchallenge.beacon.BeaconManager bm) {
        this.beaconManager = bm;
    }

    private io.github.joonas.mcchallenge.beacon.BeaconManager beaconManager;

    /**
     * "Tag X von Y" (Realtime) – X = Tage seit Challenge-Start, Y = Tage bis Ende.
     */
    private String getDayLine() {
        long startTime = db.getChallengeStartTime();
        String endDate = db.getChallengeEndDate();
        if (startTime == 0) return "§eTag - von -";

        LocalDate start = java.time.Instant.ofEpochMilli(startTime).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        LocalDate end = LocalDate.parse(endDate);
        LocalDate today = LocalDate.now();

        long dayX = ChronoUnit.DAYS.between(start, today) + 1;
        long totalDays = ChronoUnit.DAYS.between(start, end) + 1;
        return "§eRealtime: Tag " + dayX + " von " + totalDays;
    }

    /**
     * Ingame-Tag (Minecraft-Tag = 24000 Ticks) seit Challenge-Start.
     */
    private String getIngameDayLine(Player p) {
        long startTime = db.getChallengeStartTime();
        if (startTime == 0) return "§bIngame: Tag -";
        long worldTime = p.getWorld().getTime(); // ticks seit Welterschaffung
        // Ingame-Tage seit Challenge-Start: wir speichern start time als world-time? Einfacher: Differenz in Tagen
        // Wir nutzen: aktueller Welt-Tag - Tag bei Start. Dafür Start-Weltzeit speichern – vereinfacht: wir zählen ab start_time realtime
        // Besser: ingame tag = world.getFullTime() / 24000; speichern wir start full time in challenge_state
        long startFullTime = getChallengeStartFullTime();
        if (startFullTime == 0) return "§bIngame: Tag -";
        long currentDay = worldTime / 24000;
        long startDay = startFullTime / 24000;
        long ingameDay = (currentDay - startDay) + 1;
        return "§bIngame: Tag " + Math.max(1, ingameDay);
    }

    private long getChallengeStartFullTime() {
        try (var rs = db.executeQuery("SELECT value FROM challenge_state WHERE key = 'start_fulltime'")) {
            if (rs != null && rs.next()) return Long.parseLong(rs.getString("value"));
        } catch (Exception e) { e.printStackTrace(); }
        return 0;
    }

    private String formatTime(int seconds) {
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m";
        return seconds + "s";
    }

    private String formatDistance(int meters) {
        if (meters >= 1000) return (meters / 1000) + " km";
        return meters + " m";
    }
}
