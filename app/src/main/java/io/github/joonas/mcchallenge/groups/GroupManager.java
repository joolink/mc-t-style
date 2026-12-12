package io.github.joonas.mcchallenge.groups;

import io.github.joonas.mcchallenge.database.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

public class GroupManager {

    private final DatabaseManager db;
    private final int minSize;
    private final int maxSize;

    public GroupManager(DatabaseManager db, int minSize, int maxSize) {
        this.db = db;
        this.minSize = minSize;
        this.maxSize = maxSize;
    }

    public boolean createGroup(Player leader, String name) {
        if (db.getGroupIdByPlayer(leader.getUniqueId()) != null) {
            leader.sendMessage("§cDu bist bereits in einer Gruppe!");
            return false;
        }
        if (db.getGroupIdByName(name) != null) {
            leader.sendMessage("§cEine Gruppe mit diesem Namen existiert bereits!");
            return false;
        }
        int groupId = db.createGroup(name, leader.getUniqueId());
        db.addGroupMember(groupId, leader.getUniqueId());
        leader.sendMessage("§aGruppe '" + name + "' erstellt! Du bist der Sprecher.");
        return true;
    }

    /**
     * Einladung senden – muss vom Target akzeptiert werden (/challenge gruppe accept).
     */
    public void invite(Player leader, Player target) {
        Integer groupId = db.getGroupIdByPlayer(leader.getUniqueId());
        if (groupId == null) {
            leader.sendMessage("§cDu bist in keiner Gruppe!");
            return;
        }
        if (!db.getGroupLeader(groupId).equals(leader.getUniqueId())) {
            leader.sendMessage("§cNur der Gruppensprecher kann einladen!");
            return;
        }
        if (db.getGroupSize(groupId) >= maxSize) {
            leader.sendMessage("§cGruppe ist voll (max " + maxSize + ")!");
            return;
        }
        if (db.getGroupIdByPlayer(target.getUniqueId()) != null) {
            leader.sendMessage("§c" + target.getName() + " ist bereits in einer Gruppe!");
            return;
        }
        db.executeUpdate(
            "INSERT INTO group_invites (group_id, invited_uuid, invited_at) VALUES (?, ?, ?)",
            groupId, target.getUniqueId().toString(), System.currentTimeMillis());
        String groupName = db.getGroupName(groupId);
        leader.sendMessage("§aEinladung an " + target.getName() + " für '" + groupName + "' gesendet!");
        target.sendMessage("§e📨 Du wurdest in die Gruppe §6'" + groupName + "' §eeingeladen!");
        target.sendMessage("§eAkzeptieren: §a/challenge gruppe accept §e| Ablehnen: §c/challenge gruppe deny");
    }

    /**
     * Einladung akzeptieren.
     */
    public void acceptInvite(Player player) {
        try (var rs = db.executeQuery(
                "SELECT group_id FROM group_invites WHERE invited_uuid = ? ORDER BY invited_at DESC LIMIT 1",
                player.getUniqueId().toString())) {
            if (rs != null && rs.next()) {
                int groupId = rs.getInt("group_id");
                String groupName = db.getGroupName(groupId);
                if (db.getGroupSize(groupId) >= maxSize) {
                    player.sendMessage("§cGruppe ist inzwischen voll!");
                    return;
                }
                db.addGroupMember(groupId, player.getUniqueId());
                db.executeUpdate("DELETE FROM group_invites WHERE invited_uuid = ?", player.getUniqueId().toString());
                player.sendMessage("§a✅ Du bist der Gruppe '" + groupName + "' beigetreten!");
                return;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        player.sendMessage("§cDu hast keine offene Einladung!");
    }

    public void denyInvite(Player player) {
        db.executeUpdate("DELETE FROM group_invites WHERE invited_uuid = ?", player.getUniqueId().toString());
        player.sendMessage("§eEinladung abgelehnt.");
    }

    public void leave(Player player) {
        Integer groupId = db.getGroupIdByPlayer(player.getUniqueId());
        if (groupId == null) {
            player.sendMessage("§cDu bist in keiner Gruppe!");
            return;
        }
        String groupName = db.getGroupName(groupId);
        UUID leaderUuid = db.getGroupLeader(groupId);

        if (leaderUuid.equals(player.getUniqueId())) {
            // Leader verlässt → Gruppe auflösen oder neuen Leader wählen?
            List<UUID> members = db.getGroupMembers(groupId);
            if (members.size() <= 1) {
                db.deleteGroup(groupId);
                player.sendMessage("§eGruppe '" + groupName + "' aufgelöst (leer).");
            } else {
                // Nächstes Mitglied wird Leader
                UUID newLeader = members.stream().filter(m -> !m.equals(player.getUniqueId())).findFirst().orElse(null);
                db.removeGroupMember(groupId, player.getUniqueId());
                if (newLeader != null) {
                    db.executeUpdate("UPDATE groups SET leader_uuid = ? WHERE id = ?",
                            newLeader.toString(), groupId);
                    Player newLeaderPlayer = Bukkit.getPlayer(newLeader);
                    if (newLeaderPlayer != null) {
                        newLeaderPlayer.sendMessage("§eDu bist jetzt Sprecher der Gruppe '" + groupName + "'!");
                    }
                }
                player.sendMessage("§eDu hast die Gruppe '" + groupName + "' verlassen.");
            }
        } else {
            db.removeGroupMember(groupId, player.getUniqueId());
            player.sendMessage("§eDu hast die Gruppe '" + groupName + "' verlassen.");
        }
    }

    public void info(Player player) {
        Integer groupId = db.getGroupIdByPlayer(player.getUniqueId());
        if (groupId == null) {
            player.sendMessage("§cDu bist in keiner Gruppe!");
            return;
        }
        String name = db.getGroupName(groupId);
        UUID leader = db.getGroupLeader(groupId);
        List<UUID> members = db.getGroupMembers(groupId);

        player.sendMessage("§6=== Gruppe: " + name + " ===");
        player.sendMessage("§7Sprecher: §e" + (Bukkit.getPlayer(leader) != null ? Bukkit.getPlayer(leader).getName() : "offline"));
        player.sendMessage("§7Mitglieder (" + members.size() + "/" + maxSize + "):");
        for (UUID m : members) {
            Player p = Bukkit.getPlayer(m);
            String playerName = p != null ? p.getName() : "offline";
            String marker = m.equals(leader) ? " §6★" : "";
            player.sendMessage("  §f- " + playerName + marker);
        }
    }

    public Integer getGroupOf(Player player) {
        return db.getGroupIdByPlayer(player.getUniqueId());
    }

    public int getGroupSum(int groupId, String statColumn) {
        int sum = 0;
        for (UUID member : db.getGroupMembers(groupId)) {
            sum += db.getStat(member, statColumn);
        }
        return sum;
    }
}
