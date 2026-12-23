package com.minxsmp.aegis;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class ChatModManager implements Listener {

    private final MinxAegis plugin;
    private final LegacyComponentSerializer legacySerializer = LegacyComponentSerializer.legacyAmpersand();
    private final PlainTextComponentSerializer plainSerializer = PlainTextComponentSerializer.plainText();

    private final Map<UUID, Long> lastMessageTime = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> warningCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> mutedUntil = new ConcurrentHashMap<>();

    // Regex patterns for server IPs and URLs
    private static final Pattern IP_PATTERN = Pattern.compile(
            "(?i)\\b(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?\\b|" +
            "\\b[a-z0-9-]+\\.(?:aternos\\.me|falixsrv\\.me|minehut\\.gg|gg|net|org|com|xyz|fun|tk|ml|ply\\.gg)\\b"
    );

    private static final Pattern LINK_PATTERN = Pattern.compile(
            "(?i)(?:https?://|www\\.)\\S+"
    );

    public ChatModManager(MinxAegis plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        lastMessageTime.remove(uuid);
        warningCounts.remove(uuid);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!plugin.getConfig().getBoolean("chat-mod.enabled", true)) return;

        Player player = event.getPlayer();
        if (player.hasPermission("minxaegis.bypass")) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();

        // 1. Check if player is currently auto-muted
        Long muteEnd = mutedUntil.get(uuid);
        if (muteEnd != null) {
            if (now < muteEnd) {
                event.setCancelled(true);
                long remainingMin = Math.max(1, (muteEnd - now) / 60_000L);
                sendMessage(player, plugin.getMessage("chat-mod.auto-muted",
                        "&cYou have been muted for {minutes} minutes for repeated violations.")
                        .replace("{minutes}", String.valueOf(remainingMin)));
                return;
            } else {
                mutedUntil.remove(uuid);
            }
        }

        String rawMessage = plainSerializer.serialize(event.message());
        String lowerMessage = rawMessage.toLowerCase(Locale.ROOT);

        // 2. Anti-Spam Cooldown Check
        if (plugin.getConfig().getBoolean("chat-mod.anti-spam", true)) {
            long cooldownMs = plugin.getConfig().getLong("chat-mod.spam-cooldown-ms", 1500L);
            Long lastTime = lastMessageTime.get(uuid);
            if (lastTime != null && (now - lastTime) < cooldownMs) {
                event.setCancelled(true);
                sendMessage(player, plugin.getMessage("chat-mod.spam-warning",
                        "&cPlease stop spamming! Wait a moment between messages."));
                addViolation(player, "Spam");
                return;
            }
            lastMessageTime.put(uuid, now);
        }

        // 3. Block Server IPs & Links
        boolean blockIps = plugin.getConfig().getBoolean("chat-mod.block-server-ips", true);
        boolean blockLinks = plugin.getConfig().getBoolean("chat-mod.block-links", true);
        if ((blockIps && IP_PATTERN.matcher(rawMessage).find())
                || (blockLinks && LINK_PATTERN.matcher(rawMessage).find())) {
            event.setCancelled(true);
            sendMessage(player, plugin.getMessage("chat-mod.blocked-ip",
                    "&cAdvertising other server IPs or links is not allowed!"));
            plugin.addLog("ChatMod blocked IP/link from " + player.getName() + ": " + rawMessage);
            addViolation(player, "Advertising IP/Link");
            return;
        }

        // 4. Blocked Words Filter
        List<String> blockedWords = plugin.getConfig().getStringList("chat-mod.blocked-words");
        for (String word : blockedWords) {
            if (word == null || word.isBlank()) continue;
            String check = word.toLowerCase(Locale.ROOT);
            if (lowerMessage.contains(check)) {
                event.setCancelled(true);
                sendMessage(player, plugin.getMessage("chat-mod.blocked-word",
                        "&cWatch your language! That word is not allowed."));
                plugin.addLog("ChatMod blocked bad word from " + player.getName());
                addViolation(player, "Bad Language");
                return;
            }
        }
    }

    private void addViolation(Player player, String reason) {
        UUID uuid = player.getUniqueId();
        int count = warningCounts.merge(uuid, 1, Integer::sum);
        if (count >= 4) {
            warningCounts.remove(uuid);
            int muteMinutes = plugin.getConfig().getInt("chat-mod.auto-mute-minutes", 10);
            mutedUntil.put(uuid, System.currentTimeMillis() + (muteMinutes * 60_000L));
            sendMessage(player, plugin.getMessage("chat-mod.auto-muted",
                    "&cYou have been muted for {minutes} minutes for repeated violations.")
                    .replace("{minutes}", String.valueOf(muteMinutes)));
            plugin.addLog("ChatMod auto-muted " + player.getName() + " for " + muteMinutes + "m (" + reason + ").");
        }
    }

    private void sendMessage(Player player, String msg) {
        String prefix = plugin.getMessage("prefix", "&c&l[MinxAegis] &7");
        player.sendMessage(legacySerializer.deserialize(prefix + msg));
    }
}
