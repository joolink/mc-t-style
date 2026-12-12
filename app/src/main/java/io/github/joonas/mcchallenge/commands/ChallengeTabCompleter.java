package io.github.joonas.mcchallenge.commands;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class ChallengeTabCompleter implements TabCompleter {

    private static final List<String> ROOT = Arrays.asList(
            "start", "ende", "backup", "restore", "status", "stats", "top",
            "gruppe", "truhe", "discord", "dashboard", "wette", "debug", "claimstatus");

    private static final List<String> TOP_KATS = Arrays.asList(
            "spielzeit", "bloecke", "topblock", "strecke", "todes", "kills",
            "beacons", "biome", "tiere", "punkte", "diamant", "smaragd", "totems");

    private static final List<String> WETTE_KATS = Arrays.asList(
            "spielzeit", "bloecke", "strecke", "todes", "kills",
            "diamant", "smaragd", "totems", "punkte", "biome", "tiere");

    private static final List<String> GRUPPE_SUB = Arrays.asList(
            "erstellen", "einladen", "accept", "deny", "verlassen", "info");

    private static final List<String> TRUHE_SUB = Arrays.asList("claim", "reset");

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player p)) return List.of();
        boolean isAdmin = p.isOp() || p.hasPermission("mctchallenge.admin");

        if (args.length == 1) {
            return filter(ROOT, args[0]);
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "top":
                if (args.length == 2) return filter(TOP_KATS, args[1]);
                break;
            case "wette":
                // /challenge wette <du> <kat> <Y> <Z> <währung> <anzahl>
                // args[1] = du (eigener name, keine vorschläge), args[2] = kategorie
                if (args.length == 2) return filter(WETTE_KATS, args[1]); // direkt kategorie nach "wette"
                if (args.length == 3 || args.length == 4) {
                    return Bukkit.getOnlinePlayers().stream()
                            .map(Player::getName)
                            .filter(n -> n.toLowerCase().startsWith(args[args.length - 1].toLowerCase()))
                            .collect(Collectors.toList());
                }
                if (args.length == 5) return filter(Arrays.asList("diamond", "emerald"), args[4]);
                // accept als subcommand an erster stelle
                if (args.length == 2 && args[1].equalsIgnoreCase("accept")) return List.of("accept");
                break;
            case "gruppe":
                if (args.length == 2) return filter(GRUPPE_SUB, args[1]);
                if (args.length == 3 && args[1].equalsIgnoreCase("einladen")) {
                    return Bukkit.getOnlinePlayers().stream()
                            .map(Player::getName)
                            .filter(n -> n.toLowerCase().startsWith(args[2].toLowerCase()))
                            .collect(Collectors.toList());
                }
                break;
            case "truhe":
                if (args.length == 2) return filter(TRUHE_SUB, args[1]);
                if (args.length == 3 && args[1].equalsIgnoreCase("reset") && isAdmin) {
                    return Bukkit.getOnlinePlayers().stream()
                            .map(Player::getName)
                            .filter(n -> n.toLowerCase().startsWith(args[2].toLowerCase()))
                            .collect(Collectors.toList());
                }
                break;
            case "dashboard":
                if (args.length == 2) return filter(Arrays.asList("total", "daily"), args[1]);
                break;
            case "stats":
                if (args.length == 2) {
                    return Bukkit.getOnlinePlayers().stream()
                            .map(Player::getName)
                            .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase()))
                            .collect(Collectors.toList());
                }
                break;
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase();
        return options.stream().filter(o -> o.toLowerCase().startsWith(p)).collect(Collectors.toList());
    }
}
