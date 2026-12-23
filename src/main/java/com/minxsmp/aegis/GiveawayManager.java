package com.minxsmp.aegis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class GiveawayManager {

    private final MinxAegis plugin;
    private BukkitTask randomTask;
    private BukkitTask weeklyTask;
    private final Random random = new Random();
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();

    private String lastWeeklyRunKey = "";
    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");

    public GiveawayManager(MinxAegis plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("giveaway.enabled", true)) {
            return;
        }

        if (plugin.getConfig().getBoolean("giveaway.random.enabled", true)) {
            scheduleNextRandomGiveaway();
        }

        if (plugin.getConfig().getBoolean("giveaway.weekly.enabled", true)) {
            startWeeklyChecker();
        }
    }

    public void stop() {
        if (randomTask != null) {
            randomTask.cancel();
            randomTask = null;
        }
        if (weeklyTask != null) {
            weeklyTask.cancel();
            weeklyTask = null;
        }
    }

    public void scheduleNextRandomGiveaway() {
        if (randomTask != null) {
            randomTask.cancel();
        }

        int minHours = Math.max(1, plugin.getConfig().getInt("giveaway.random.min-hours", 5));
        int maxHours = Math.max(minHours, plugin.getConfig().getInt("giveaway.random.max-hours", 10));
        int hours = minHours + random.nextInt((maxHours - minHours) + 1);
        long delayTicks = hours * 3600L * 20L;

        randomTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (plugin.getConfig().getBoolean("giveaway.enabled", true)
                        && plugin.getConfig().getBoolean("giveaway.random.enabled", true)) {
                    runRandomGiveaway();
                }
                scheduleNextRandomGiveaway();
            }
        }.runTaskLater(plugin, delayTicks);
    }

    private void startWeeklyChecker() {
        // Check every 30 seconds for exact IST day/hour/minute match
        weeklyTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!plugin.getConfig().getBoolean("giveaway.enabled", true)
                        || !plugin.getConfig().getBoolean("giveaway.weekly.enabled", true)) {
                    return;
                }

                ZonedDateTime nowIst = ZonedDateTime.now(IST_ZONE);
                String targetDayStr = plugin.getConfig().getString("giveaway.weekly.day-of-week", "SUNDAY").toUpperCase();
                int targetHour = plugin.getConfig().getInt("giveaway.weekly.hour-ist", 1);
                int targetMinute = plugin.getConfig().getInt("giveaway.weekly.minute-ist", 0);

                DayOfWeek targetDay;
                try {
                    targetDay = DayOfWeek.valueOf(targetDayStr);
                } catch (IllegalArgumentException e) {
                    targetDay = DayOfWeek.SUNDAY;
                }

                String runKey = nowIst.getYear() + "-" + nowIst.getDayOfYear() + "-" + targetHour + ":" + targetMinute;
                if (nowIst.getDayOfWeek() == targetDay
                        && nowIst.getHour() == targetHour
                        && nowIst.getMinute() == targetMinute
                        && !runKey.equals(lastWeeklyRunKey)) {
                    lastWeeklyRunKey = runKey;
                    runWeeklyGiveaway();
                }
            }
        }.runTaskTimer(plugin, 20L * 10, 20L * 30);
    }

    public void runRandomGiveaway() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.isEmpty()) {
            plugin.addLog("Random giveaway skipped (no players online).");
            return;
        }

        List<String> rewards = plugin.getConfig().getStringList("giveaway.random.rewards");
        if (rewards.isEmpty()) {
            rewards = List.of("DIAMOND:16", "GOLDEN_APPLE:8");
        }

        String chosen = rewards.get(random.nextInt(rewards.size()));
        String[] parts = chosen.split(":");
        Material mat = Material.matchMaterial(parts[0].trim());
        int amount = parts.length > 1 ? parseSafeInt(parts[1].trim(), 1) : 1;

        if (mat == null) {
            mat = Material.DIAMOND;
            amount = 8;
        }

        Player winner = players.get(random.nextInt(players.size()));
        ItemStack stack = new ItemStack(mat, amount);
        winner.getInventory().addItem(stack).values()
                .forEach(drop -> winner.getWorld().dropItemNaturally(winner.getLocation(), drop));

        String display = amount + "x " + mat.name().replace("_", " ");
        announceWinner(winner, display);
        plugin.addLog("Random Giveaway won by " + winner.getName() + " (" + display + ")");
    }

    public void runWeeklyGiveaway() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.isEmpty()) {
            broadcast(plugin.getMessage("giveaway.no-players",
                    "&7[GIVEAWAY] Skipped giveaway because no players are online."));
            plugin.addLog("Weekly giveaway skipped (no players online).");
            return;
        }

        Player winner = players.get(random.nextInt(players.size()));
        String command = plugin.getConfig().getString("giveaway.weekly.reward-command", "give {player} spawner 64")
                .replace("{player}", winner.getName());
        String display = plugin.getConfig().getString("giveaway.weekly.reward-display", "64x Iron Golem Spawners");

        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        announceWinner(winner, display);
        plugin.addLog("BIG WEEKLY Giveaway won by " + winner.getName() + " (" + display + ")");
    }

    private void announceWinner(Player winner, String rewardDisplay) {
        String msg = plugin.getMessage("giveaway.winner-broadcast",
                "&6&l[GIVEAWAY] &aCongratulations &f{player}&a! You won &e{reward}&a!")
                .replace("{player}", winner.getName())
                .replace("{reward}", rewardDisplay);
        broadcast(msg);

        Component title = serializer.deserialize(plugin.getMessage("giveaway.winner-title", "&6&lYOU WON!"));
        Component sub = serializer.deserialize(plugin.getMessage("giveaway.winner-subtitle", "&eReward: {reward}")
                .replace("{reward}", rewardDisplay));
        winner.showTitle(Title.title(title, sub,
                Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(3000), Duration.ofMillis(500))));
        winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
    }

    private void broadcast(String raw) {
        String prefix = plugin.getMessage("prefix", "&c&l[MinxAegis] &7");
        Bukkit.getServer().sendMessage(serializer.deserialize(prefix + raw));
    }

    private int parseSafeInt(String value, int fallback) {
        try {
            return Math.max(1, Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
