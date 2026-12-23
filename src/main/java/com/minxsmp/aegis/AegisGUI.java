package com.minxsmp.aegis;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

public class AegisGUI implements Listener {

    private final MinxAegis plugin;
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();
    private final String guiTitleRaw = "&c&lMinxAegis &8| &7AI Control Panel";

    public AegisGUI(MinxAegis plugin) {
        this.plugin = plugin;
    }

    public void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, serializer.deserialize(guiTitleRaw));

        // Background Glass Filler
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, "&8", List.of());
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, filler);
        }

        // Server Status & Live TPS/RAM (Slot 4)
        double tps = getServerTps();
        Runtime runtime = Runtime.getRuntime();
        long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
        long maxMb = runtime.maxMemory() / (1024 * 1024);
        int botPing = plugin.getAdminBotManager().getCurrentPing();

        inv.setItem(4, createItem(Material.NETHER_STAR, "&b&lServer & AI Status", List.of(
                "&7TPS: &a" + String.format("%.2f", tps),
                "&7RAM: &e" + usedMb + "MB &7/ &e" + maxMb + "MB",
                "&7Online Players: &f" + Bukkit.getOnlinePlayers().size(),
                "&7Admin Bot Ping: &a" + botPing + "ms",
                "&7Next Cleanup: &f" + plugin.getCleanupManager().getSecondsRemaining() + "s"
        )));

        // Module Toggles
        inv.setItem(10, createToggleItem("cleanup.enabled", "Smart Cleanup",
                "Auto item wipe & partial mob limiter.", Material.BUCKET));
        inv.setItem(11, createToggleItem("lag-guard.enabled", "Anti-Lag Guard",
                "4-6s scanner, AIR wipe & auto-ban.", Material.REDSTONE_TORCH));
        inv.setItem(12, createToggleItem("anticheat.enabled", "AI Anti-Cheat",
                "Fly, Speed, Reach & X-Ray protection.", Material.DIAMOND_SWORD));
        inv.setItem(13, createToggleItem("chat-mod.enabled", "Chat Moderation",
                "Anti-spam, bad words & IP blocker.", Material.PAPER));
        inv.setItem(14, createToggleItem("giveaway.enabled", "Auto Giveaway",
                "Random & Sunday 1:00 AM IST big giveaway.", Material.CHEST));
        inv.setItem(15, createToggleItem("admin-bot.enabled", "Admin Bot",
                "TAB status & patrolling guardian.", Material.ARMOR_STAND));

        // Action Buttons
        inv.setItem(19, createItem(Material.CLOCK, "&e&lForce Cleanup Now", List.of(
                "&7Click to instantly remove dropped items",
                "&7and apply partial mob limiter."
        )));
        inv.setItem(20, createItem(Material.ENDER_PEARL, "&d&lSummon Admin Bot", List.of(
                "&7Click to teleport the AI Admin Bot",
                "&7to your current location."
        )));
        inv.setItem(21, createItem(Material.GOLD_INGOT, "&6&lRun Random Giveaway", List.of(
                "&7Click to trigger a random giveaway",
                "&7for online players right now."
        )));
        inv.setItem(22, createItem(Material.BOOK, "&f&lRecent Incident Logs", getRecentLogLore()));
        inv.setItem(23, createItem(Material.EMERALD, "&a&lReload Config & Messages", List.of(
                "&7Click to reload config.yml and",
                "&7messages.yml without restarting."
        )));
        inv.setItem(25, createItem(Material.BARRIER, "&c&lClose Menu", List.of(
                "&7Click to close this panel."
        )));

        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.8f, 1.2f);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Component expectedTitle = serializer.deserialize(guiTitleRaw);
        if (!event.getView().title().equals(expectedTitle)) return;

        event.setCancelled(true);
        if (event.getCurrentItem() == null || event.getCurrentItem().getType() == Material.AIR) return;

        int slot = event.getRawSlot();
        switch (slot) {
            case 10 -> toggleModule(player, "cleanup.enabled", "Smart Cleanup");
            case 11 -> toggleModule(player, "lag-guard.enabled", "Anti-Lag Guard");
            case 12 -> toggleModule(player, "anticheat.enabled", "AI Anti-Cheat");
            case 13 -> toggleModule(player, "chat-mod.enabled", "Chat Moderation");
            case 14 -> toggleModule(player, "giveaway.enabled", "Auto Giveaway");
            case 15 -> toggleModule(player, "admin-bot.enabled", "Admin Bot");
            case 19 -> {
                plugin.getCleanupManager().forceCleanupNow();
                sendPrefixMsg(player, "&aForced world cleanup executed!");
                player.closeInventory();
            }
            case 20 -> {
                plugin.getAdminBotManager().teleportTo(player);
                sendPrefixMsg(player, "&aAdmin Bot teleported to you!");
                player.closeInventory();
            }
            case 21 -> {
                plugin.getGiveawayManager().runRandomGiveaway();
                sendPrefixMsg(player, "&aTriggered a random giveaway!");
                player.closeInventory();
            }
            case 23 -> {
                plugin.reloadAll();
                sendPrefixMsg(player, plugin.getMessage("admin.reloaded",
                        "&aMinxAegis configuration and messages reloaded successfully!"));
                open(player);
            }
            case 25 -> player.closeInventory();
            default -> {
                return;
            }
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1.0f, 1.0f);
    }

    private void toggleModule(Player player, String path, String displayName) {
        boolean current = plugin.getConfig().getBoolean(path, true);
        boolean next = !current;
        plugin.getConfig().set(path, next);
        plugin.saveConfig();

        // Restart relevant tasks cleanly
        if (path.equals("cleanup.enabled")) {
            if (next) plugin.getCleanupManager().start();
            else plugin.getCleanupManager().stop();
        } else if (path.equals("lag-guard.enabled")) {
            if (next) plugin.getLagGuardManager().start();
            else plugin.getLagGuardManager().stop();
        } else if (path.equals("giveaway.enabled")) {
            if (next) plugin.getGiveawayManager().start();
            else plugin.getGiveawayManager().stop();
        } else if (path.equals("admin-bot.enabled")) {
            if (next) plugin.getAdminBotManager().start();
            else plugin.getAdminBotManager().stop();
        }

        String stateStr = next ? "&aON" : "&cOFF";
        String msg = plugin.getMessage("admin.module-toggled", "&eModule &f{module} &eis now &l{state}&e.")
                .replace("{module}", displayName)
                .replace("{state}", stateStr);
        sendPrefixMsg(player, msg);
        open(player);
    }

    private ItemStack createToggleItem(String path, String name, String desc, Material mat) {
        boolean enabled = plugin.getConfig().getBoolean(path, true);
        String status = enabled ? "&a&lENABLED" : "&c&lDISABLED";
        return createItem(mat, "&f&l" + name, List.of(
                "&7" + desc,
                "&7Status: " + status,
                "",
                "&eClick to toggle ON/OFF"
        ));
    }

    private List<String> getRecentLogLore() {
        List<String> logs = plugin.getRecentLogs();
        List<String> lore = new ArrayList<>();
        if (logs.isEmpty()) {
            lore.add("&7No incidents recorded yet.");
        } else {
            for (String entry : logs) {
                lore.add("&8- &7" + entry);
            }
        }
        return lore;
    }

    private ItemStack createItem(Material mat, String name, List<String> loreLines) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(serializer.deserialize(name));
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(serializer.deserialize(line));
            }
            meta.lore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void sendPrefixMsg(Player player, String msg) {
        String prefix = plugin.getMessage("prefix", "&c&l[MinxAegis] &7");
        player.sendMessage(serializer.deserialize(prefix + msg));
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
