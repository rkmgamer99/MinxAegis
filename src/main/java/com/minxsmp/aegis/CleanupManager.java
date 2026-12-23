package com.minxsmp.aegis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class CleanupManager {

    private final MinxAegis plugin;
    private BukkitTask scheduledTask;
    private int secondsRemaining;
    private boolean emergencyActive = false;
    private final Random random = new Random();
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();

    public CleanupManager(MinxAegis plugin) {
        this.plugin = plugin;
        resetTimer();
    }

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("cleanup.enabled", true)) {
            return;
        }

        scheduledTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!plugin.getConfig().getBoolean("cleanup.enabled", true)) {
                    return;
                }

                // Emergency check every 10 seconds if not already in countdown
                if (!emergencyActive && secondsRemaining > 15 && secondsRemaining % 10 == 0) {
                    int totalItems = countDroppedItems();
                    int threshold = plugin.getConfig().getInt("cleanup.emergency-item-threshold", 300);
                    if (totalItems >= threshold) {
                        triggerEmergencyCleanup();
                        return;
                    }
                }

                secondsRemaining--;

                if (secondsRemaining == 120 && plugin.getConfig().getBoolean("cleanup.warnings.two-minutes", true)) {
                    broadcastTwoMinuteWarning();
                } else if (secondsRemaining > 0 && secondsRemaining <= plugin.getConfig().getInt("cleanup.warnings.countdown-from", 10)) {
                    broadcastCountdown(secondsRemaining);
                } else if (secondsRemaining <= 0) {
                    performCleanup();
                    emergencyActive = false;
                    resetTimer();
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void stop() {
        if (scheduledTask != null) {
            scheduledTask.cancel();
            scheduledTask = null;
        }
    }

    public void resetTimer() {
        int minutes = plugin.getConfig().getInt("cleanup.interval-minutes", 30);
        this.secondsRemaining = Math.max(1, minutes) * 60;
    }

    public void triggerEmergencyCleanup() {
        this.emergencyActive = true;
        this.secondsRemaining = plugin.getConfig().getInt("cleanup.warnings.countdown-from", 10);
        String msg = plugin.getMessage("cleanup.emergency-chat",
                "&c&lHIGH ENTITY LOAD! &eEmergency cleanup starting in &c10 seconds&e...");
        broadcastChat(msg);
    }

    public void forceCleanupNow() {
        performCleanup();
        emergencyActive = false;
        resetTimer();
    }

    public int getSecondsRemaining() {
        return secondsRemaining;
    }

    private int countDroppedItems() {
        int count = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity instanceof Item) {
                    count++;
                }
            }
        }
        return count;
    }

    private void broadcastTwoMinuteWarning() {
        String chat = plugin.getMessage("cleanup.warning-two-minutes-chat",
                "&eGround items & extra mobs will be cleaned up in &c2 minutes&e!");
        String titleStr = plugin.getMessage("cleanup.warning-two-minutes-title", "&c&lCLEANUP IN 2 MIN");
        String subtitleStr = plugin.getMessage("cleanup.warning-two-minutes-subtitle",
                "&7Pick up your valuable dropped items!");

        broadcastChat(chat);
        broadcastTitle(titleStr, subtitleStr, 500, 2500, 500);
        playSoundAll(plugin.getConfig().getString("cleanup.sounds.tick", "UI_BUTTON_CLICK"));
    }

    private void broadcastCountdown(int seconds) {
        String sec = String.valueOf(seconds);
        String chat = plugin.getMessage("cleanup.countdown-chat",
                "&eWorld cleanup in &c{seconds}&e seconds...").replace("{seconds}", sec);
        String titleStr = plugin.getMessage("cleanup.countdown-title",
                "&c&l{seconds}").replace("{seconds}", sec);
        String subtitleStr = plugin.getMessage("cleanup.countdown-subtitle",
                "&eCleaning up in {seconds}s...").replace("{seconds}", sec);

        broadcastChat(chat);
        broadcastTitle(titleStr, subtitleStr, 100, 800, 100);
        playSoundAll(plugin.getConfig().getString("cleanup.sounds.tick", "UI_BUTTON_CLICK"));
    }

    private void performCleanup() {
        int removedItems = 0;
        int removedMobs = 0;

        boolean mobLimiterEnabled = plugin.getConfig().getBoolean("cleanup.mob-limiter.enabled", true);
        int triggerThreshold = plugin.getConfig().getInt("cleanup.mob-limiter.trigger-threshold", 20);
        int removeMin = plugin.getConfig().getInt("cleanup.mob-limiter.remove-min", 8);
        int removeMax = plugin.getConfig().getInt("cleanup.mob-limiter.remove-max", 9);

        boolean protectNametagged = plugin.getConfig().getBoolean("cleanup.mob-limiter.protect-nametagged", true);
        boolean protectVillagers = plugin.getConfig().getBoolean("cleanup.mob-limiter.protect-villagers", true);
        boolean protectGolems = plugin.getConfig().getBoolean("cleanup.mob-limiter.protect-iron-golems", true);
        boolean protectTamed = plugin.getConfig().getBoolean("cleanup.mob-limiter.protect-tamed-pets", true);

        for (World world : Bukkit.getWorlds()) {
            // 1. Remove dropped ground items
            for (Entity entity : world.getEntities()) {
                if (entity instanceof Item) {
                    entity.remove();
                    removedItems++;
                }
            }

            // 2. Partial Mob Limiter per loaded chunk (keeps farms alive)
            if (mobLimiterEnabled) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    List<LivingEntity> removableMobs = new ArrayList<>();
                    for (Entity entity : chunk.getEntities()) {
                        if (!(entity instanceof LivingEntity living)) continue;
                        if (entity instanceof Player) continue;
                        if (entity instanceof ArmorStand) continue;
                        if (protectVillagers && entity instanceof Villager) continue;
                        if (protectGolems && entity instanceof IronGolem) continue;
                        if (protectTamed && entity instanceof Tameable tameable && tameable.isTamed()) continue;
                        if (protectNametagged && entity.customName() != null) continue;

                        removableMobs.add(living);
                    }

                    if (removableMobs.size() >= triggerThreshold) {
                        int range = Math.max(1, (removeMax - removeMin) + 1);
                        int toRemove = removeMin + random.nextInt(range);
                        int limit = Math.min(toRemove, removableMobs.size());
                        for (int i = 0; i < limit; i++) {
                            removableMobs.get(i).remove();
                            removedMobs++;
                        }
                    }
                }
            }
        }

        String itemsStr = String.valueOf(removedItems);
        String mobsStr = String.valueOf(removedMobs);

        String chat = plugin.getMessage("cleanup.complete-chat",
                "&aCleanup complete! Removed &f{items} &adropped items and &f{mobs} &aextra mobs.")
                .replace("{items}", itemsStr).replace("{mobs}", mobsStr);
        String titleStr = plugin.getMessage("cleanup.complete-title", "&a&lCLEANUP DONE");
        String subtitleStr = plugin.getMessage("cleanup.complete-subtitle",
                "&7Removed {items} items & {mobs} extra mobs.")
                .replace("{items}", itemsStr).replace("{mobs}", mobsStr);

        broadcastChat(chat);
        broadcastTitle(titleStr, subtitleStr, 250, 2000, 500);
        playSoundAll(plugin.getConfig().getString("cleanup.sounds.complete", "ENTITY_EXPERIENCE_ORB_PICKUP"));

        plugin.addLog("Cleanup removed " + removedItems + " items & " + removedMobs + " extra mobs.");
    }

    private void broadcastChat(String raw) {
        String prefix = plugin.getMessage("prefix", "&c&l[MinxAegis] &7");
        Component comp = serializer.deserialize(prefix + raw);
        Bukkit.getServer().sendMessage(comp);
    }

    private void broadcastTitle(String titleRaw, String subRaw, long fadeInMs, long stayMs, long fadeOutMs) {
        Component titleComp = serializer.deserialize(titleRaw);
        Component subComp = serializer.deserialize(subRaw);
        Title.Times times = Title.Times.times(
                Duration.ofMillis(fadeInMs),
                Duration.ofMillis(stayMs),
                Duration.ofMillis(fadeOutMs)
        );
        Title title = Title.title(titleComp, subComp, times);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.showTitle(title);
        }
    }

    private void playSoundAll(String soundName) {
        if (soundName == null || soundName.isEmpty()) return;
        Sound sound;
        try {
            sound = Sound.valueOf(soundName.toUpperCase());
        } catch (IllegalArgumentException e) {
            sound = Sound.UI_BUTTON_CLICK;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(player.getLocation(), sound, 1.0f, 1.0f);
        }
    }
}
