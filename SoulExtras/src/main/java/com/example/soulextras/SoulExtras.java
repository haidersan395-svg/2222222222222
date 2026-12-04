package com.example.soulextras;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class SoulExtras extends JavaPlugin implements CommandExecutor, TabCompleter {
    private NamespacedKey heartKey;
    private Team glowTeam;
    private final Set<UUID> glowing = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        heartKey = new NamespacedKey(this, "soul_heart");
        setupGlowTeam();

        Bukkit.getPluginManager().registerEvents(new HeartListener(this), this);

        if (getConfig().getBoolean("head-lock.enabled", true)) {
            HeadLockListener lock = new HeadLockListener(this);
            Bukkit.getPluginManager().registerEvents(lock, this);
            lock.startFreezeTask();
        }

        // Re-apply the effects every second while the item is active.
        new BukkitRunnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (hasActiveHeart(p)) applyEffects(p);
                    else if (glowing.contains(p.getUniqueId())) clearGlow(p);
                }
            }
        }.runTaskTimer(this, 20L, 20L);

        PluginCommand cmd = getCommand("soulheart");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        getLogger().info("SoulExtras enabled.");
    }

    @Override
    public void onDisable() {
        if (glowTeam != null) {
            for (String entry : new HashSet<>(glowTeam.getEntries())) glowTeam.removeEntry(entry);
        }
    }

    // ------------------------------------------------------------ Soul Heart
    public ItemStack createHeart(int amount) {
        Material mat = Material.matchMaterial(getConfig().getString("item.material", "HEART_OF_THE_SEA"));
        if (mat == null || !mat.isItem()) mat = Material.HEART_OF_THE_SEA;

        ItemStack item = new ItemStack(mat, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&',
            getConfig().getString("item.name", "&c&lSoul Heart")));

        List<String> lore = new ArrayList<>();
        lore.add(ChatColor.GRAY + "Carry it to gain:");
        addLore(lore, "Strength", getConfig().getInt("heart.strength", 2));
        addLore(lore, "Resistance", getConfig().getInt("heart.resistance", 2));
        addLore(lore, "Health Boost", getConfig().getInt("heart.health-boost", 2));
        if (getConfig().getBoolean("heart.no-hunger", true)) {
            lore.add(ChatColor.GREEN + "No hunger");
        }
        if (glowEnabled()) {
            lore.add(ChatColor.DARK_PURPLE + "Dark purple glow");
        }
        meta.setLore(lore);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(heartKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private void addLore(List<String> lore, String name, int level) {
        if (level > 0) lore.add(ChatColor.GREEN + name + " " + level);
    }

    public boolean isHeart(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return false;
        Byte flag = stack.getItemMeta().getPersistentDataContainer().get(heartKey, PersistentDataType.BYTE);
        return flag != null && flag == (byte) 1;
    }

    public boolean hasActiveHeart(Player p) {
        String mode = getConfig().getString("heart.active-when", "INVENTORY").toUpperCase(Locale.ROOT);
        if (mode.equals("HAND")) {
            return isHeart(p.getInventory().getItemInMainHand()) || isHeart(p.getInventory().getItemInOffHand());
        }
        for (ItemStack s : p.getInventory().getContents()) {
            if (isHeart(s)) return true;
        }
        return false;
    }

    public boolean noHunger() {
        return getConfig().getBoolean("heart.no-hunger", true);
    }

    private void applyEffects(Player p) {
        give(p, PotionEffectType.STRENGTH, getConfig().getInt("heart.strength", 2));
        give(p, PotionEffectType.RESISTANCE, getConfig().getInt("heart.resistance", 2));
        give(p, PotionEffectType.HEALTH_BOOST, getConfig().getInt("heart.health-boost", 2));
        if (glowEnabled()) applyGlow(p);
    }

    // ------------------------------------------------------------ glow
    public boolean glowEnabled() {
        return getConfig().getBoolean("heart.glow", true);
    }

    private void setupGlowTeam() {
        if (Bukkit.getScoreboardManager() == null) return;
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = board.getTeam("soulheart_glow");
        if (team == null) team = board.registerNewTeam("soulheart_glow");

        ChatColor color = ChatColor.DARK_PURPLE;
        try {
            ChatColor parsed = ChatColor.valueOf(
                getConfig().getString("heart.glow-color", "DARK_PURPLE").toUpperCase(Locale.ROOT));
            if (parsed.isColor()) color = parsed;
        } catch (IllegalArgumentException ignored) { }
        team.setColor(color);

        // clean leftovers from a previous crash
        for (String entry : new HashSet<>(team.getEntries())) team.removeEntry(entry);
        glowTeam = team;
    }

    private void applyGlow(Player p) {
        // the outline color comes from the scoreboard team of the player
        if (glowTeam != null) {
            Scoreboard board = glowTeam.getScoreboard();
            Team current = board.getEntryTeam(p.getName());
            if (current == null) glowTeam.addEntry(p.getName());
        }
        p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 40, 0, true, false, false));
        glowing.add(p.getUniqueId());
    }

    public void clearGlow(Player p) {
        if (glowTeam != null) glowTeam.removeEntry(p.getName());
        p.removePotionEffect(PotionEffectType.GLOWING);
        glowing.remove(p.getUniqueId());
    }

    private void give(Player p, PotionEffectType type, int level) {
        if (level <= 0) return;
        // 40 ticks, refreshed every 20 ticks; no particles, icon visible
        p.addPotionEffect(new PotionEffect(type, 40, level - 1, true, false, true));
    }

    // ------------------------------------------------------------ command
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("soulextras.admin")) {
            sender.sendMessage(ChatColor.RED + "You do not have permission.");
            return true;
        }
        if (args.length < 1 || !args[0].equalsIgnoreCase("give")) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /soulheart give [player] [amount]");
            return true;
        }
        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage(ChatColor.RED + "Player not online."); return true; }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(ChatColor.RED + "Specify a player.");
            return true;
        }
        int amount = 1;
        if (args.length >= 3) {
            try { amount = Math.max(1, Math.min(64, Integer.parseInt(args[2]))); }
            catch (NumberFormatException ex) { sender.sendMessage(ChatColor.RED + "Amount must be a number."); return true; }
        }
        var leftover = target.getInventory().addItem(createHeart(amount));
        for (ItemStack rest : leftover.values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), rest);
        }
        sender.sendMessage(ChatColor.GREEN + "Gave " + amount + "x Soul Heart to " + target.getName() + ".");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("soulextras.admin")) return Collections.emptyList();
        if (args.length == 1) return "give".startsWith(args[0].toLowerCase(Locale.ROOT)) ? List.of("give") : List.of();
        if (args.length == 2) {
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }
}
