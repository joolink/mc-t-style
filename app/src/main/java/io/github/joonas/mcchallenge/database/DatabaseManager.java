package io.github.joonas.mcchallenge.database;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

public class DatabaseManager {

    private Connection connection;
    private final File dataFolder;
    private final File databaseFile;

    public DatabaseManager(File dataFolder) {
        this.dataFolder = dataFolder;
        this.databaseFile = new File(dataFolder, "stats.db");
    }

    public void connect() throws SQLException {
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.getAbsolutePath());
        createTables();
        migrate();
    }

    private void migrate() throws SQLException {
        // Spalten nachträglich hinzufügen falls Tabelle schon existiert
        String[] alterStatements = {
            "ALTER TABLE player_stats ADD COLUMN blocks_placed INTEGER DEFAULT 0",
            "ALTER TABLE player_stats ADD COLUMN animal_kills INTEGER DEFAULT 0"
        };
        for (String sql : alterStatements) {
            try (Statement stmt = connection.createStatement()) {
                stmt.execute(sql);
            } catch (SQLException e) {
                // Spalte existiert bereits – ignorieren
            }
        }
    }

    private void createTables() throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            // Gruppen
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS groups (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT UNIQUE NOT NULL,
                    leader_uuid TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                )
                """);
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS group_members (
                    group_id INTEGER NOT NULL,
                    player_uuid TEXT NOT NULL,
                    joined_at INTEGER NOT NULL,
                    PRIMARY KEY (group_id, player_uuid),
                    FOREIGN KEY (group_id) REFERENCES groups(id)
                )
                """);

            // Spieler-Stats
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS player_stats (
                    uuid TEXT PRIMARY KEY,
                    player_name TEXT NOT NULL,
                    playtime_seconds INTEGER DEFAULT 0,
                    deaths INTEGER DEFAULT 0,
                    monster_kills INTEGER DEFAULT 0,
                    player_kills INTEGER DEFAULT 0,
                    creeper_deaths INTEGER DEFAULT 0,
                    animals_bred INTEGER DEFAULT 0,
                    totems_used INTEGER DEFAULT 0,
                    beacons_placed INTEGER DEFAULT 0,
                    max_build_height INTEGER DEFAULT 0,
                    biomes_visited INTEGER DEFAULT 0,
                    advancement_points INTEGER DEFAULT 0,
                    blocks_placed INTEGER DEFAULT 0,
                    animal_kills INTEGER DEFAULT 0
                )
                """);

            // Truhen-Einreichungen
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS chest_deposits (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    uuid TEXT NOT NULL,
                    item_type TEXT NOT NULL,
                    amount INTEGER NOT NULL,
                    deposited_at INTEGER NOT NULL
                )
                """);

            // Truhen-Claims (welcher Spieler hat welche Truhe)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS chest_claims (
                    uuid TEXT PRIMARY KEY,
                    chest_x INTEGER NOT NULL,
                    chest_y INTEGER NOT NULL,
                    chest_z INTEGER NOT NULL,
                    world TEXT NOT NULL
                )
                """);

            // Aktueller Truheninhalt pro Spieler (wird bei jedem Schließen aktualisiert, nicht geleert)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS chest_current (
                    uuid TEXT NOT NULL,
                    item_type TEXT NOT NULL,
                    amount INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY (uuid, item_type)
                )
                """);

            // Achievements
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS achievements (
                    uuid TEXT NOT NULL,
                    advancement_key TEXT NOT NULL,
                    points INTEGER DEFAULT 1,
                    unlocked_at INTEGER NOT NULL,
                    PRIMARY KEY (uuid, advancement_key)
                )
                """);

            // PvP-Einvernehmnis
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS pvp_consents (
                    uuid_a TEXT NOT NULL,
                    uuid_b TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    PRIMARY KEY (uuid_a, uuid_b)
                )
                """);

            // Gruppen-Einladungen (pending)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS group_invites (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    group_id INTEGER NOT NULL,
                    invited_uuid TEXT NOT NULL,
                    invited_at INTEGER NOT NULL
                )
                """);

            // Wetten
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS wagers (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    creator_uuid TEXT NOT NULL,
                    player_a TEXT NOT NULL,
                    player_b TEXT NOT NULL,
                    category TEXT NOT NULL,
                    currency TEXT NOT NULL,
                    amount INTEGER NOT NULL,
                    created_at INTEGER NOT NULL,
                    resolved INTEGER DEFAULT 0,
                    winner TEXT,
                    resolved_at INTEGER,
                    accepted INTEGER DEFAULT 0
                )
                """);

            // platzierte Beacons (owner, position) – kein periodischer Scan nötig
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS placed_beacons (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    owner_uuid TEXT NOT NULL,
                    world TEXT NOT NULL,
                    x INTEGER NOT NULL,
                    y INTEGER NOT NULL,
                    z INTEGER NOT NULL,
                    tier INTEGER DEFAULT 1,
                    placed_at INTEGER NOT NULL
                )
                """);

            // Challenge-Status
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS challenge_state (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """);

            // Stats-Reset-Tracking (welche Spieler wurden beim Challenge-Start resettet)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS stats_reset (
                    uuid TEXT PRIMARY KEY,
                    reset_at INTEGER NOT NULL
                )
                """);

            // Dashboard-Einstellung pro Spieler (persistent)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS dashboard_settings (
                    uuid TEXT PRIMARY KEY,
                    enabled INTEGER NOT NULL DEFAULT 0,
                    mode TEXT NOT NULL DEFAULT 'total'
                )
                """);

            // Tägliche Snapshots für Diff-Anzeige (Discord)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS daily_snapshots (
                    date TEXT NOT NULL,
                    uuid TEXT NOT NULL,
                    stat TEXT NOT NULL,
                    value INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY (date, uuid, stat)
                )
                """);

            // Live-Cache der internen Stats (wird alle 20s aktualisiert, für Offline-Abfragen)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS live_stats (
                    uuid TEXT NOT NULL,
                    stat TEXT NOT NULL,
                    value INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (uuid, stat)
                )
                """);

            // Live-Cache für Text-Werte (z.B. Block-Namen)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS live_stats_text (
                    uuid TEXT NOT NULL,
                    stat TEXT NOT NULL,
                    value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (uuid, stat)
                )
                """);
        }
    }

    // ===== Challenge State =====

    public void setChallengeActive(boolean active) {
        executeUpdate("INSERT OR REPLACE INTO challenge_state (key, value) VALUES ('active', ?)",
                active ? "true" : "false");
    }

    public boolean isChallengeActive() {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT value FROM challenge_state WHERE key = 'active'")) {
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString("value").equals("true");
            }
        } catch (SQLException e) {
            return false;
        }
    }

    public void setChallengeEnded(boolean ended) {
        executeUpdate("INSERT OR REPLACE INTO challenge_state (key, value) VALUES ('ended', ?)",
                ended ? "true" : "false");
    }

    public boolean isChallengeEnded() {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT value FROM challenge_state WHERE key = 'ended'")) {
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString("value").equals("true");
            }
        } catch (SQLException e) {
            return false;
        }
    }

    // ===== Stats-Reset =====

    public void markPlayerReset(UUID uuid) {
        executeUpdate("INSERT OR REPLACE INTO stats_reset (uuid, reset_at) VALUES (?, ?)",
                uuid.toString(), System.currentTimeMillis());
    }

    public boolean isPlayerReset(UUID uuid) {
        try (ResultSet rs = executeQuery(
                "SELECT 1 FROM stats_reset WHERE uuid = ?", uuid.toString())) {
            return rs != null && rs.next();
        } catch (SQLException e) {
            return false;
        }
    }

    public void clearAllResets() {
        executeUpdate("DELETE FROM stats_reset");
    }

    public void clearAllStats() {
        executeUpdate("DELETE FROM player_stats");
        executeUpdate("DELETE FROM chest_deposits");
        executeUpdate("DELETE FROM achievements");
        executeUpdate("DELETE FROM stats_reset");
    }

    // ===== Dashboard-Settings =====

    public void setDashboardEnabled(UUID uuid, boolean enabled) {
        executeUpdate(
            "INSERT INTO dashboard_settings (uuid, enabled) VALUES (?, ?) " +
            "ON CONFLICT(uuid) DO UPDATE SET enabled = excluded.enabled",
            uuid.toString(), enabled ? 1 : 0);
    }

    public boolean isDashboardEnabled(UUID uuid) {
        try (ResultSet rs = executeQuery(
                "SELECT enabled FROM dashboard_settings WHERE uuid = ?", uuid.toString())) {
            if (rs != null && rs.next()) return rs.getInt("enabled") == 1;
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return false;
    }

    public void setDashboardMode(UUID uuid, String mode) {
        executeUpdate(
            "INSERT INTO dashboard_settings (uuid, enabled, mode) VALUES (?, 1, ?) " +
            "ON CONFLICT(uuid) DO UPDATE SET mode = excluded.mode",
            uuid.toString(), mode);
    }

    public String getDashboardMode(UUID uuid) {
        try (ResultSet rs = executeQuery(
                "SELECT mode FROM dashboard_settings WHERE uuid = ?", uuid.toString())) {
            if (rs != null && rs.next()) return rs.getString("mode");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return "total";
    }

    // ===== Tägliche Snapshots (für Diff) =====

    public void saveSnapshot(String date, UUID uuid, String stat, int value) {
        executeUpdate(
            "INSERT OR REPLACE INTO daily_snapshots (date, uuid, stat, value) VALUES (?, ?, ?, ?)",
            date, uuid.toString(), stat, value);
    }

    public int getSnapshot(String date, UUID uuid, String stat) {
        try (ResultSet rs = executeQuery(
                "SELECT value FROM daily_snapshots WHERE date = ? AND uuid = ? AND stat = ?",
                date, uuid.toString(), stat)) {
            if (rs != null && rs.next()) return rs.getInt("value");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0;
    }

    public java.util.Map<String, Integer> getSnapshotForPlayer(String date, UUID uuid) {
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        try (ResultSet rs = executeQuery(
                "SELECT stat, value FROM daily_snapshots WHERE date = ? AND uuid = ?",
                date, uuid.toString())) {
            while (rs != null && rs.next()) {
                map.put(rs.getString("stat"), rs.getInt("value"));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return map;
    }

    // ===== Live-Cache (interne Stats gespiegelt) =====

    public void setLiveStat(UUID uuid, String stat, int value) {
        executeUpdate(
            "INSERT INTO live_stats (uuid, stat, value, updated_at) VALUES (?, ?, ?, ?) " +
            "ON CONFLICT(uuid, stat) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at",
            uuid.toString(), stat, value, System.currentTimeMillis());
    }

    public int getLiveStat(UUID uuid, String stat) {
        try (ResultSet rs = executeQuery(
                "SELECT value FROM live_stats WHERE uuid = ? AND stat = ?",
                uuid.toString(), stat)) {
            if (rs != null && rs.next()) return rs.getInt("value");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0;
    }

    public java.util.Map<String, Integer> getAllLiveStats(UUID uuid) {
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        try (ResultSet rs = executeQuery(
                "SELECT stat, value FROM live_stats WHERE uuid = ?", uuid.toString())) {
            while (rs != null && rs.next()) {
                map.put(rs.getString("stat"), rs.getInt("value"));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return map;
    }

    // ===== Live-Stat als Text (z.B. Block-Name) =====

    public void setLiveStatText(UUID uuid, String stat, String value) {
        executeUpdate(
            "INSERT INTO live_stats_text (uuid, stat, value, updated_at) VALUES (?, ?, ?, ?) " +
            "ON CONFLICT(uuid, stat) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at",
            uuid.toString(), stat, value, System.currentTimeMillis());
    }

    public String getLiveStatText(UUID uuid, String stat) {
        try (ResultSet rs = executeQuery(
                "SELECT value FROM live_stats_text WHERE uuid = ? AND stat = ?",
                uuid.toString(), stat)) {
            if (rs != null && rs.next()) return rs.getString("value");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return "";
    }

    // ===== Challenge-Start/Ende (für "Tag X von Y") =====

    public void setChallengeStartTime(long timestamp) {
        executeUpdate("INSERT OR REPLACE INTO challenge_state (key, value) VALUES ('start_time', ?)",
                String.valueOf(timestamp));
    }

    public long getChallengeStartTime() {
        try (ResultSet rs = executeQuery("SELECT value FROM challenge_state WHERE key = 'start_time'")) {
            if (rs != null && rs.next()) return Long.parseLong(rs.getString("value"));
        } catch (Exception e) {
            e.printStackTrace();
        }
        return 0;
    }

    public void setChallengeEndDate(String date) {
        executeUpdate("INSERT OR REPLACE INTO challenge_state (key, value) VALUES ('end_date', ?)", date);
    }

    public String getChallengeEndDate() {
        try (ResultSet rs = executeQuery("SELECT value FROM challenge_state WHERE key = 'end_date'")) {
            if (rs != null && rs.next()) return rs.getString("value");
        } catch (Exception e) {
            e.printStackTrace();
        }
        return "2026-12-31"; // Default: 31.12.2026
    }

    // ===== Backup =====

    public File createBackup() throws IOException {
        File backupDir = new File(dataFolder, "backups");
        if (!backupDir.exists()) {
            backupDir.mkdirs();
        }
        // Durchnummerierung finden
        int num = 1;
        File backup;
        do {
            backup = new File(backupDir, String.format("backup_%03d.db", num++));
        } while (backup.exists());

        Files.copy(databaseFile.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return backup;
    }

    public File getLatestBackup() {
        File backupDir = new File(dataFolder, "backups");
        if (!backupDir.exists()) return null;
        File[] files = backupDir.listFiles((d, n) -> n.endsWith(".db"));
        if (files == null || files.length == 0) return null;
        File latest = files[0];
        for (File f : files) {
            if (f.lastModified() > latest.lastModified()) latest = f;
        }
        return latest;
    }

    public void restoreFromBackup(File backup) throws IOException, SQLException {
        if (connection != null) {
            connection.close();
        }
        Files.copy(backup.toPath(), databaseFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        connect();
    }

    // ===== Generische Helfer =====

    public void executeUpdate(String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public int executeUpdateWithId(String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql, new String[]{"id"})) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            // Fallback: letzte ID manuell holen
            try (ResultSet rs = executeQuery("SELECT last_insert_rowid() as id")) {
                if (rs != null && rs.next()) return rs.getInt("id");
            } catch (SQLException e2) {
                e2.printStackTrace();
            }
        }
        return -1;
    }

    public ResultSet executeQuery(String sql, Object... params) {
        try {
            PreparedStatement ps = connection.prepareStatement(sql);
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            return ps.executeQuery();
        } catch (SQLException e) {
            e.printStackTrace();
            return null;
        }
    }

    // ===== Spieler-Stats =====

    public void initPlayer(UUID uuid, String name) {
        executeUpdate(
            "INSERT OR IGNORE INTO player_stats (uuid, player_name) VALUES (?, ?)",
            uuid.toString(), name);
    }

    public void incrementStat(UUID uuid, String name, String column) {
        executeUpdate(
            "INSERT INTO player_stats (uuid, player_name, " + column + ") VALUES (?, ?, 1) " +
            "ON CONFLICT(uuid) DO UPDATE SET " + column + " = " + column + " + 1, player_name = excluded.player_name",
            uuid.toString(), name);
    }

    public void addToStat(UUID uuid, String name, String column, int amount) {
        executeUpdate(
            "INSERT INTO player_stats (uuid, player_name, " + column + ") VALUES (?, ?, ?) " +
            "ON CONFLICT(uuid) DO UPDATE SET " + column + " = " + column + " + ?, player_name = excluded.player_name",
            uuid.toString(), name, amount, amount);
    }

    public void setStat(UUID uuid, String name, String column, int value) {
        executeUpdate(
            "INSERT INTO player_stats (uuid, player_name, " + column + ") VALUES (?, ?, ?) " +
            "ON CONFLICT(uuid) DO UPDATE SET " + column + " = ?, player_name = excluded.player_name",
            uuid.toString(), name, value, value);
    }

    public int getStat(UUID uuid, String column) {
        try (ResultSet rs = executeQuery(
                "SELECT " + column + " FROM player_stats WHERE uuid = ?", uuid.toString())) {
            if (rs != null && rs.next()) {
                return rs.getInt(column);
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0;
    }

    // ===== Truhen =====

    public void addChestDeposit(UUID uuid, String itemType, int amount) {
        executeUpdate(
            "INSERT INTO chest_deposits (uuid, item_type, amount, deposited_at) VALUES (?, ?, ?, ?)",
            uuid.toString(), itemType, amount, System.currentTimeMillis());
    }

    /**
     * Setzt den aktuellen Truheninhalt (UPSERT). Truhe wird NICHT geleert.
     */
    public void setChestCurrent(UUID uuid, String itemType, int amount) {
        executeUpdate(
            "INSERT INTO chest_current (uuid, item_type, amount) VALUES (?, ?, ?) " +
            "ON CONFLICT(uuid, item_type) DO UPDATE SET amount = excluded.amount",
            uuid.toString(), itemType, amount);
    }

    public int getChestTotal(UUID uuid, String itemType) {
        // Aktueller Truheninhalt
        try (ResultSet rs = executeQuery(
                "SELECT amount FROM chest_current WHERE uuid = ? AND item_type = ?",
                uuid.toString(), itemType)) {
            if (rs != null && rs.next()) return rs.getInt("amount");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        // Fallback: alte Einzahlungen summieren
        try (ResultSet rs = executeQuery(
                "SELECT SUM(amount) as total FROM chest_deposits WHERE uuid = ? AND item_type = ?",
                uuid.toString(), itemType)) {
            if (rs != null && rs.next()) return rs.getInt("total");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0;
    }

    // ===== Gruppen =====

    public int createGroup(String name, UUID leaderUuid) {
        executeUpdate("INSERT INTO groups (name, leader_uuid, created_at) VALUES (?, ?, ?)",
                name, leaderUuid.toString(), System.currentTimeMillis());
        try (ResultSet rs = executeQuery("SELECT last_insert_rowid()")) {
            if (rs != null && rs.next()) return rs.getInt(1);
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return -1;
    }

    public void addGroupMember(int groupId, UUID uuid) {
        executeUpdate("INSERT OR IGNORE INTO group_members (group_id, player_uuid, joined_at) VALUES (?, ?, ?)",
                groupId, uuid.toString(), System.currentTimeMillis());
    }

    public Integer getGroupIdByPlayer(UUID uuid) {
        try (ResultSet rs = executeQuery(
                "SELECT group_id FROM group_members WHERE player_uuid = ?", uuid.toString())) {
            if (rs != null && rs.next()) return rs.getInt("group_id");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }

    public Integer getGroupIdByName(String name) {
        try (ResultSet rs = executeQuery("SELECT id FROM groups WHERE name = ?", name)) {
            if (rs != null && rs.next()) return rs.getInt("id");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }

    public String getGroupName(int groupId) {
        try (ResultSet rs = executeQuery("SELECT name FROM groups WHERE id = ?", groupId)) {
            if (rs != null && rs.next()) return rs.getString("name");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }

    public UUID getGroupLeader(int groupId) {
        try (ResultSet rs = executeQuery("SELECT leader_uuid FROM groups WHERE id = ?", groupId)) {
            if (rs != null && rs.next()) return UUID.fromString(rs.getString("leader_uuid"));
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }

    public java.util.List<UUID> getGroupMembers(int groupId) {
        java.util.List<UUID> members = new java.util.ArrayList<>();
        try (ResultSet rs = executeQuery(
                "SELECT player_uuid FROM group_members WHERE group_id = ?", groupId)) {
            while (rs != null && rs.next()) {
                members.add(UUID.fromString(rs.getString("player_uuid")));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return members;
    }

    public void removeGroupMember(int groupId, UUID uuid) {
        executeUpdate("DELETE FROM group_members WHERE group_id = ? AND player_uuid = ?",
                groupId, uuid.toString());
    }

    public void deleteGroup(int groupId) {
        executeUpdate("DELETE FROM group_members WHERE group_id = ?", groupId);
        executeUpdate("DELETE FROM groups WHERE id = ?", groupId);
    }

    public int getGroupSize(int groupId) {
        try (ResultSet rs = executeQuery(
                "SELECT COUNT(*) as cnt FROM group_members WHERE group_id = ?", groupId)) {
            if (rs != null && rs.next()) return rs.getInt("cnt");
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0;
    }

    public void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
    }
}
