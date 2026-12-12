package io.github.joonas.mcchallenge.stats;

import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

/**
 * Liest interne Minecraft-Statistiken aus (player.getStatistic()).
 * Diese sind server-seitig persistent und ohne extra Events.
 */
public class StatsReader {

    // ===== Interne Stats =====

    public static int getPlaytimeSeconds(Player p) {
        return p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20;
    }

    public static int getDeaths(Player p) {
        return p.getStatistic(Statistic.DEATHS);
    }

    public static int getPlayerKills(Player p) {
        return p.getStatistic(Statistic.PLAYER_KILLS);
    }

    public static int getMonsterKills(Player p) {
        int total = 0;
        for (EntityType type : EntityType.values()) {
            if (type.getEntityClass() != null &&
                org.bukkit.entity.Monster.class.isAssignableFrom(type.getEntityClass())) {
                try {
                    total += p.getStatistic(Statistic.KILL_ENTITY, type);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return total;
    }

    public static int getBlocksMined(Player p, Material material) {
        try {
            return p.getStatistic(Statistic.MINE_BLOCK, material);
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    public static int getTotalBlocksMined(Player p) {
        int total = 0;
        for (Material mat : Material.values()) {
            if (mat.isBlock()) {
                total += getBlocksMined(p, mat);
            }
        }
        return total;
    }

    /**
     * Zurückgelegte Strecke in Metern (Gehen + Sprinten).
     */
    public static int getDistanceWalked(Player p) {
        int walk = p.getStatistic(Statistic.WALK_ONE_CM);
        int sprint = p.getStatistic(Statistic.SPRINT_ONE_CM);
        return (walk + sprint) / 100; // cm → Meter
    }

    /**
     * Meist abgebauter Block-Typ (aus interner Statistik MINE_BLOCK pro Material).
     */
    public static String getTopMinedBlock(Player p) {
        String top = "NONE";
        int max = 0;
        for (Material mat : Material.values()) {
            if (mat.isBlock()) {
                int count = getBlocksMined(p, mat);
                if (count > max) {
                    max = count;
                    top = mat.name();
                }
            }
        }
        return top;
    }

    public static int getTopMinedBlockCount(Player p) {
        int max = 0;
        for (Material mat : Material.values()) {
            if (mat.isBlock()) {
                max = Math.max(max, getBlocksMined(p, mat));
            }
        }
        return max;
    }

    // ===== Reset aller relevanten Stats auf 0 =====

    public static void resetAllStats(Player p) {
        p.setStatistic(Statistic.PLAY_ONE_MINUTE, 0);
        p.setStatistic(Statistic.DEATHS, 0);
        p.setStatistic(Statistic.PLAYER_KILLS, 0);
        p.setStatistic(Statistic.WALK_ONE_CM, 0);
        p.setStatistic(Statistic.SPRINT_ONE_CM, 0);
        // KILL_ENTITY pro EntityType
        for (EntityType type : EntityType.values()) {
            try {
                p.setStatistic(Statistic.KILL_ENTITY, type, 0);
            } catch (IllegalArgumentException ignored) {
            }
        }
        // MINE_BLOCK pro Material
        for (Material mat : Material.values()) {
            if (mat.isBlock()) {
                try {
                    p.setStatistic(Statistic.MINE_BLOCK, mat, 0);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }
}
