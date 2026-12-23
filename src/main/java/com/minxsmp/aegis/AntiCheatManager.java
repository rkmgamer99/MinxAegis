package com.minxsmp.aegis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.Date;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntiCheatManager implements Listener {

    private final MinxAegis plugin;
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();

    private final Map<UUID, Integer> violations = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> oreBreaks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastOreWindow = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBlockBreak = new ConcurrentHashMap<>();

    private static final Set<Material> VALUABLE_ORES = EnumSet.of(
            Material.DIAMOND_ORE,
            Material.DEEPSLATE_DIAMOND_ORE,
            Material.ANCIENT_DEBRIS,
            Material.EMERALD_ORE,
            Material.DEEPSLATE_EMERALD_ORE
    );

    public AntiCheatManager(MinxAegis plugin) {
        this.plugin = plugin;
    }

    public void clearPlayer(UUID uuid) {
        violations.remove(uuid);
        oreBreaks.remove(uuid);
        lastOreWindow.remove(uuid);
        lastBlockBreak.remove(uuid);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
    }

    private boolean isExempt(Player player) {
        if (!plugin.getConfig().getBoolean("anticheat.enabled", true)) return true;
        if (player.hasPermission("minxaegis.bypass")) return true;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return true;
        int maxPing = plugin.getConfig().getInt("anticheat.max-ping-exempt", 250);
        return player.getPing() > maxPing;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (isExempt(player)) return;
        if (event.getTo() == null) return;

        double dx = event.getTo().getX() - event.getFrom().getX();
        double dy = event.getTo().getY() - event.getFrom().getY();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        double horizontalDist = Math.hypot(dx, dz);

        // 1. Speed Check
        if (plugin.getConfig().getBoolean("anticheat.checks.speed", true)) {
            if (!player.isGliding() && !player.isInsideVehicle() && !player.hasPotionEffect(PotionEffectType.SPEED)) {
                if (horizontalDist > 1.35) {
                    flag(player, "Speed Hack", 2);
                }
            }
        }

        // 2. Fly Check (ascending while not allowed to fly and not on ground)
        if (plugin.getConfig().getBoolean("anticheat.checks.fly", true)) {
            if (!player.getAllowFlight() && !player.isGliding() && !player.isInWater()
                    && !player.isClimbing() && !player.hasPotionEffect(PotionEffectType.LEVITATION)
                    && !player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
                if (dy > 0.85 && player.getFallDistance() == 0 && !event.getFrom().getBlock().getType().isSolid()) {
                    flag(player, "Fly Hack", 2);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        if (isExempt(player)) return;

        // 3. KillAura / Reach Check
        if (plugin.getConfig().getBoolean("anticheat.checks.killaura-reach", true)) {
            double distance = player.getLocation().distance(event.getEntity().getLocation());
            if (distance > 5.8) {
                flag(player, "KillAura / Reach", 2);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (isExempt(player)) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        Block block = event.getBlock();

        // 4. FastBreak Check
        if (plugin.getConfig().getBoolean("anticheat.checks.fast-break", true)) {
            Long last = lastBlockBreak.put(uuid, now);
            if (last != null && (now - last) < 40 && block.getType().getHardness() > 1.0f) {
                flag(player, "FastBreak", 1);
            }
        }

        // 5. Suspicious X-Ray Mining Check
        if (plugin.getConfig().getBoolean("anticheat.checks.suspicious-xray", true)
                && VALUABLE_ORES.contains(block.getType())) {
            long windowStart = lastOreWindow.getOrDefault(uuid, now);
            if (now - windowStart > 60_000L) {
                lastOreWindow.put(uuid, now);
                oreBreaks.put(uuid, 1);
            } else {
                int count = oreBreaks.merge(uuid, 1, Integer::sum);
                if (count >= 18) {
                    oreBreaks.put(uuid, 0);
                    flagXray(player);
                }
            }
        }
    }

    private void flag(Player player, String checkName, int weight) {
        UUID uuid = player.getUniqueId();
        int total = violations.merge(uuid, weight, Integer::sum);
        int maxVl = plugin.getConfig().getInt("anticheat.max-violations", 8);

        plugin.addLog("AntiCheat flag: " + player.getName() + " -> " + checkName + " (VL: " + total + "/" + maxVl + ")");

        if (total >= maxVl && plugin.getConfig().getBoolean("anticheat.auto-ban", true)) {
            violations.remove(uuid);
            String banScreenRaw = plugin.getMessage("bans.anticheat",
                    "&c&lYou have been BANNED from this server!\n\n&7Reason: &fHacking / Illegal Client Detected ({check})\n&7Details: &eFlagged by MinxAegis AI Anti-Cheat\n&7Appeals: &fContact the server owner.")
                    .replace("{check}", checkName);
            Component banScreen = serializer.deserialize(banScreenRaw);

            player.ban(banScreenRaw, (Date) null, "MinxAegis AI");
            player.kick(banScreen);

            Bukkit.getServer().sendMessage(serializer.deserialize(
                    plugin.getMessage("prefix", "&c&l[MinxAegis] &7")
                            + "&f" + player.getName() + " &cwas auto-banned for &e" + checkName + "&c."
            ));
        }
    }

    private void flagXray(Player player) {
        plugin.addLog("X-Ray Alert: " + player.getName() + " mined an unusually high amount of valuable ores.");
        if (plugin.getConfig().getBoolean("anticheat.auto-ban", true)) {
            String banScreenRaw = plugin.getMessage("bans.xray",
                    "&c&lYou have been BANNED from this server!\n\n&7Reason: &fSuspicious X-Ray Mining Detected\n&7Details: &eFlagged by MinxAegis AI\n&7Appeals: &fContact the server owner.");
            Component banScreen = serializer.deserialize(banScreenRaw);

            player.ban(banScreenRaw, (Date) null, "MinxAegis AI");
            player.kick(banScreen);

            Bukkit.getServer().sendMessage(serializer.deserialize(
                    plugin.getMessage("prefix", "&c&l[MinxAegis] &7")
                            + "&f" + player.getName() + " &cwas auto-banned for &eSuspicious X-Ray Mining&c."
            ));
        }
    }
}
