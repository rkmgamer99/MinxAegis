package com.minxsmp.aegis;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public class MinxAegis extends JavaPlugin implements CommandExecutor {

    private File messagesFile;
    private FileConfiguration messagesConfig;

    private CleanupManager cleanupManager;
    private LagGuardManager lagGuardManager;
    private AntiCheatManager antiCheatManager;
    private ChatModManager chatModManager;
    private GiveawayManager giveawayManager;
    private AdminBotManager adminBotManager;
    private AegisGUI aegisGUI;

    private final List<String> recentLogs = Collections.synchronizedList(new ArrayList<>());
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss");
    private final LegacyComponentSerializer serializer = LegacyComponentSerializer.legacyAmpersand();

    @Override
    public void onEnable() {
        // 1. Load config.yml & messages.yml
        saveDefaultConfig();
        loadMessagesConfig();

        // 2. Initialize all managers
        cleanupManager = new CleanupManager(this);
        lagGuardManager = new LagGuardManager(this);
        antiCheatManager = new AntiCheatManager(this);
        chatModManager = new ChatModManager(this);
        giveawayManager = new GiveawayManager(this);
        adminBotManager = new AdminBotManager(this);
        aegisGUI = new AegisGUI(this);

        // 3. Register Event Listeners
        Bukkit.getPluginManager().registerEvents(lagGuardManager, this);
        Bukkit.getPluginManager().registerEvents(antiCheatManager, this);
        Bukkit.getPluginManager().registerEvents(chatModManager, this);
        Bukkit.getPluginManager().registerEvents(aegisGUI, this);

        // 4. Register /minxaegis command
        if (getCommand("minxaegis") != null) {
            getCommand("minxaegis").setExecutor(this);
        }

        // 5. Start scheduled tasks
        cleanupManager.start();
        lagGuardManager.start();
        giveawayManager.start();
        adminBotManager.start();

        addLog("MinxAegis AI enabled successfully.");
        getLogger().info("MinxAegis v" + getPluginMeta().getVersion() + " has been enabled for Minxsmp!");
    }

    @Override
    public void onDisable() {
        if (cleanupManager != null) cleanupManager.stop();
        if (lagGuardManager != null) lagGuardManager.stop();
        if (giveawayManager != null) giveawayManager.stop();
        if (adminBotManager != null) adminBotManager.stop();

        getLogger().info("MinxAegis has been disabled cleanly.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("minxaegis.admin")) {
            sender.sendMessage(serializer.deserialize(
                    getMessage("prefix", "&c&l[MinxAegis] &7")
                            + getMessage("admin.no-permission", "&cYou do not have permission to use this command.")
            ));
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            reloadAll();
            sender.sendMessage(serializer.deserialize(
                    getMessage("prefix", "&c&l[MinxAegis] &7")
                            + getMessage("admin.reloaded", "&aMinxAegis configuration and messages reloaded successfully!")
            ));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command opens the GUI and must be run by a player. Use '/minxaegis reload' from console.");
            return true;
        }

        aegisGUI.open(player);
        return true;
    }

    public void loadMessagesConfig() {
        messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
        messagesConfig = YamlConfiguration.loadConfiguration(messagesFile);
    }

    public void reloadAll() {
        reloadConfig();
        loadMessagesConfig();
        cleanupManager.start();
        lagGuardManager.start();
        giveawayManager.start();
        adminBotManager.start();
        addLog("Configuration & messages reloaded.");
    }

    public String getMessage(String path, String fallback) {
        if (messagesConfig == null) return fallback;
        return messagesConfig.getString(path, fallback);
    }

    public void addLog(String message) {
        String entry = "[" + timeFormat.format(new Date()) + "] " + message;
        recentLogs.add(0, entry);
        while (recentLogs.size() > 10) {
            recentLogs.remove(recentLogs.size() - 1);
        }
    }

    public List<String> getRecentLogs() {
        synchronized (recentLogs) {
            return new ArrayList<>(recentLogs);
        }
    }

    public CleanupManager getCleanupManager() {
        return cleanupManager;
    }

    public LagGuardManager getLagGuardManager() {
        return lagGuardManager;
    }

    public AntiCheatManager getAntiCheatManager() {
        return antiCheatManager;
    }

    public ChatModManager getChatModManager() {
        return chatModManager;
    }

    public GiveawayManager getGiveawayManager() {
        return giveawayManager;
    }

    public AdminBotManager getAdminBotManager() {
        return adminBotManager;
    }
}
