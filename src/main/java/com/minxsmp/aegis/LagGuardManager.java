package com.minxsmp.aegis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class LagGuardManager implements Listener {

    private final MinxAegis plugin;
    private BukkitTask analysisTask;
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();

    // Key: "world:chunkX:chunkZ"
    private final Map<String, Integer> chunkActivity = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> chunkBuilders = new ConcurrentHashMap<>();

    private static final Set<Material> LAG_MATERIALS = EnumSet.of(
            Material.REDSTONE_WIRE,
            Material.REPEATER,
            Material.COMPARATOR,
            Material.OBSERVER,
            Material.PISTON,
            Material.STICKY_PISTON,
            Material.PISTON_HEAD,
            Material.MOVING_PISTON,
            Material.REDSTONE_TORCH,
            Material.REDSTONE_WALL_TORCH,
            Material.LEVER,
            Material.SLIME_BLOCK,
            Material.HONEY_BLOCK,
            Material.DISPENSER,
            Material.DROPPER,
            Material.HOPPER,
            Material.TNT
    );

    public LagGuardManager(MinxAegis plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("lag-guard.enabled", true)) {
            return;
        }

        int analysisSeconds = Math.max(4, Math.min(6, plugin.getConfig().getInt("lag-guard.analysis-seconds", 5)));
        long periodTicks = analysisSeconds * 20L;

        analysisTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!plugin.getConfig().getBoolean("lag-guard.enabled", true)) {
                    chunkActivity.clear();
                    return;
                }

                int threshold = plugin.getConfig().getInt("lag-guard.redstone-update-threshold", 120);
                double tpsTrigger = plugin.getConfig().getDouble("lag-guard.tps-trigger", 17.5);
                double currentTps = getServerTps();
                boolean highPressure = currentTps <= tpsTrigger;

                for (Map.Entry<String, Integer> entry : new ArrayList<>(chunkActivity.entrySet())) {
                    String chunkKey = entry.getKey();
                    int updates = entry.getValue();

                    // Trigger if updates exceed threshold, or lower threshold if TPS is dropping
                    int effectiveThreshold = highPressure ? (int) (threshold * 0.7) : threshold;

                    if (updates >= effectiveThreshold) {
                        handleLagMachine(chunkKey, analysisSeconds);
                    }
                }

                // Reset counters for next 4-6s scan window
                chunkActivity.clear();
            }
        }.runTaskTimer(plugin, periodTicks, periodTicks);
    }

    public void stop() {
        if (analysisTask != null) {
            analysisTask.cancel();
            analysisTask = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!plugin.getConfig().getBoolean("lag-guard.enabled", true)) return;
        Material type = event.getBlock().getType();
        if (LAG_MATERIALS.contains(type)) {
            String key = getChunkKey(event.getBlock().getChunk());
            chunkBuilders.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet())
                    .add(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRedstone(BlockRedstoneEvent event) {
        if (!plugin.getConfig().getBoolean("lag-guard.enabled", true)) return;
        recordActivity(event.getBlock().getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (!plugin.getConfig().getBoolean("lag-guard.enabled", true)) return;
        recordActivity(event.getBlock().getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (!plugin.getConfig().getBoolean("lag-guard.enabled", true)) return;
        recordActivity(event.getBlock().getChunk());
    }

    private void recordActivity(Chunk chunk) {
        String key = getChunkKey(chunk);
        chunkActivity.merge(key, 1, Integer::sum);
    }

    private void handleLagMachine(String chunkKey, int analysisSeconds) {
        String[] parts = chunkKey.split(":");
        if (parts.length != 3) return;

        World world = Bukkit.getWorld(parts[0]);
        if (world == null) return;

        int cx, cz;
        try {
            cx = Integer.parseInt(parts[1]);
            cz = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return;
        }

        if (!world.isChunkLoaded(cx, cz)) return;
        Chunk chunk = world.getChunkAt(cx, cz);

        // 1. Destroy lag machine blocks (set to AIR)
        int destroyedBlocks = 0;
        if (plugin.getConfig().getBoolean("lag-guard.destroy-machine", true)) {
            int minY = world.getMinHeight();
            int maxY = world.getMaxHeight();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = minY; y < maxY; y++) {
                        Block block = chunk.getBlock(x, y, z);
                        if (LAG_MATERIALS.contains(block.getType())) {
                            block.setType(Material.AIR, false);
                            destroyedBlocks++;
                        }
                    }
                }
            }
        }

        // 2. Auto-ban all tracked builders in this chunk
        int bannedCount = 0;
        if (plugin.getConfig().getBoolean("lag-guard.auto-ban-builders", true)) {
            Set<UUID> builders = chunkBuilders.remove(chunkKey);
            if (builders != null) {
                String banScreenRaw = plugin.getMessage("bans.lag-machine",
                        "&c&lYou have been BANNED from this server!\n\n&7Reason: &fBuilding a Lag Machine\n&7Action: &fMachine destroyed & builders banned.\n&7Appeals: &fContact the server owner.")
                        .replace("{seconds}", String.valueOf(analysisSeconds));
                Component banScreen = serializer.deserialize(banScreenRaw);

                for (UUID uuid : builders) {
                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null) {
                        if (player.hasPermission("minxaegis.bypass")) continue;
                        player.ban(banScreenRaw, (Date) null, "MinxAegis AI");
                        player.kick(banScreen);
                        bannedCount++;
                    } else {
                        OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
                        if (offline.getName() != null) {
                            Bukkit.getBanList(BanList.Type.NAME)
                                    .addBan(offline.getName(), banScreenRaw, null, "MinxAegis AI");
                            bannedCount++;
                        }
                    }
                }
            }
        }

        String log = "Lag Machine wiped at [" + chunkKey + "] (" + destroyedBlocks + " blocks cleared, "
                + bannedCount + " builders banned in " + analysisSeconds + "s scan).";
        plugin.addLog(log);

        Component alert = serializer.deserialize(
                plugin.getMessage("prefix", "&c&l[MinxAegis] &7")
                        + "&c&lLAG MACHINE DESTROYED! &7Cleared &f" + destroyedBlocks
                        + " &7blocks & banned &f" + bannedCount + " &7builder(s)."
        );
        Bukkit.getServer().sendMessage(alert);
    }

    private String getChunkKey(Chunk chunk) {
        return chunk.getWorld().getName() + ":" + chunk.getX() + ":" + chunk.getZ();
    }

    private double getServerTps() {
        try {
            double[] tps = Bukkit.getTPS();
            return tps.length > 0 ? tps[0] : 20.0;
        } catch (Throwable t) {
            return 20.0;
        }
    }
}
