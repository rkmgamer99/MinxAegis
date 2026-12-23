package com.minxsmp.aegis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public class AdminBotManager {

    private final MinxAegis plugin;
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();
    private final Random random = new Random();

    private BukkitTask patrolTask;
    private BukkitTask tabUpdateTask;
    private UUID botEntityUuid;
    private int currentPing = 45;
    private boolean active = false;

    public AdminBotManager(MinxAegis plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("admin-bot.enabled", true)) {
            return;
        }

        active = true;
        spawnOrRespawnBot();

        // Update simulated ping (42-48ms) and TAB footer every 5 seconds
        tabUpdateTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!active || !plugin.getConfig().getBoolean("admin-bot.enabled", true)) {
                    return;
                }
                updateSimulatedPing();
                updateTabListForAll();
            }
        }.runTaskTimer(plugin, 20L * 2, 20L * 5);

        // Patrol around online players or spawn every X seconds
        long patrolSeconds = Math.max(10L, plugin.getConfig().getLong("admin-bot.patrol-interval-seconds", 45L));
        patrolTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!active || !plugin.getConfig().getBoolean("admin-bot.enabled", true)) {
                    return;
                }
                patrolStep();
            }
        }.runTaskTimer(plugin, 20L * 10, patrolSeconds * 20L);

        plugin.addLog("Admin Bot [" + getBotName() + "] started with simulated ping " + currentPing + "ms.");
    }

    public void stop() {
        active = false;
        if (patrolTask != null) {
            patrolTask.cancel();
            patrolTask = null;
        }
        if (tabUpdateTask != null) {
            tabUpdateTask.cancel();
            tabUpdateTask = null;
        }
        removeBotEntity();
    }

    public void teleportTo(Player target) {
        if (target == null) return;
        ArmorStand bot = getBotEntity();
        if (bot == null || !bot.isValid()) {
            spawnOrRespawnBot();
            bot = getBotEntity();
        }
        if (bot != null && bot.isValid()) {
            Location loc = target.getLocation().clone().add(2, 0, 2);
            loc.setYaw(target.getLocation().getYaw() + 180f);
            bot.teleport(loc);
            plugin.addLog("Admin Bot teleported to " + target.getName() + " for inspection.");
        }
    }

    public int getCurrentPing() {
        return currentPing;
    }

    public boolean isActive() {
        return active;
    }

    public String getBotName() {
        return plugin.getConfig().getString("admin-bot.name", "MinxAegis");
    }

    private void updateSimulatedPing() {
        int min = plugin.getConfig().getInt("admin-bot.ping-min", 42);
        int max = plugin.getConfig().getInt("admin-bot.ping-max", 48);
        if (max < min) max = min;
        currentPing = min + random.nextInt((max - min) + 1);
    }

    private void updateTabListForAll() {
        String prefix = plugin.getConfig().getString("admin-bot.display-prefix", "&c&l[AI ADMIN] &f");
        String botLine = prefix + getBotName() + " &8(&a" + currentPing + "ms&8) &7- &aWatching";
        Component footer = serializer.deserialize("\n" + botLine + "\n&7Minxsmp Protected by &cMinxAegis AI\n");

        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendPlayerListFooter(footer);
        }
    }

    private void patrolStep() {
        ArmorStand bot = getBotEntity();
        if (bot == null || !bot.isValid()) {
            spawnOrRespawnBot();
            return;
        }

        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (!players.isEmpty()) {
            Player chosen = players.get(random.nextInt(players.size()));
            double offsetX = (random.nextDouble() - 0.5) * 6.0;
            double offsetZ = (random.nextDouble() - 0.5) * 6.0;
            Location targetLoc = chosen.getLocation().clone().add(offsetX, 0.2, offsetZ);
            bot.teleport(targetLoc);
        } else if (!Bukkit.getWorlds().isEmpty()) {
            World world = Bukkit.getWorlds().get(0);
            Location spawn = world.getSpawnLocation().clone();
            double offsetX = (random.nextDouble() - 0.5) * 10.0;
            double offsetZ = (random.nextDouble() - 0.5) * 10.0;
            spawn.add(offsetX, 0, offsetZ);
            bot.teleport(spawn);
        }
    }

    private void spawnOrRespawnBot() {
        removeBotEntity();
        if (Bukkit.getWorlds().isEmpty()) return;

        World world = Bukkit.getWorlds().get(0);
        Location spawn = world.getSpawnLocation().clone().add(0.5, 0, 0.5);

        ArmorStand stand = (ArmorStand) world.spawnEntity(spawn, EntityType.ARMOR_STAND);
        String prefix = plugin.getConfig().getString("admin-bot.display-prefix", "&c&l[AI ADMIN] &f");
        stand.customName(serializer.deserialize(prefix + getBotName()));
        stand.setCustomNameVisible(true);
        stand.setInvulnerable(true);
        stand.setGravity(false);
        stand.setCanPickupItems(false);
        stand.setBasePlate(false);
        stand.setArms(true);
        stand.setPersistent(false);

        EntityEquipment equip = stand.getEquipment();
        if (equip != null) {
            equip.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
            equip.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
            equip.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
            equip.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
            equip.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
        }

        botEntityUuid = stand.getUniqueId();
    }

    private ArmorStand getBotEntity() {
        if (botEntityUuid == null) return null;
        org.bukkit.entity.Entity entity = Bukkit.getEntity(botEntityUuid);
        if (entity instanceof ArmorStand stand) {
            return stand;
        }
        return null;
    }

    private void removeBotEntity() {
        ArmorStand bot = getBotEntity();
        if (bot != null && bot.isValid()) {
            bot.remove();
        }
        botEntityUuid = null;
    }
}
