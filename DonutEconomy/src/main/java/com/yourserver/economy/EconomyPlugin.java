package com.yourserver.economy;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class EconomyPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    private final Map<UUID, Long> balances = new ConcurrentHashMap<>();
    private File dataFile;
    private long startingBalance;
    private AuctionHouse auctions;
    private ShopGui shop;
    private SidebarManager sidebar;
    private DonationEffects donations;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        startingBalance = getConfig().getLong("starting-balance", 100);
        dataFile = new File(getDataFolder(), "balances.yml");
        load();

        for (String name : List.of("balance", "pay", "baltop", "sell", "worth", "eco", "ah", "shop", "sidebar")) {
            getCommand(name).setExecutor(this);
            getCommand(name).setTabCompleter(this);
        }
        getServer().getPluginManager().registerEvents(this, this);
        auctions = new AuctionHouse(this);
        shop = new ShopGui(this);
        sidebar = new SidebarManager(this);
        donations = new DonationEffects(this);
        getServer().getPluginManager().registerEvents(auctions, this);
        getServer().getPluginManager().registerEvents(shop, this);
        getServer().getPluginManager().registerEvents(sidebar, this);
        sidebar.start();

        // Autosave every 5 minutes
        getServer().getScheduler().runTaskTimerAsynchronously(this, this::save, 6000L, 6000L);
    }

    @Override
    public void onDisable() {
        save();
        if (auctions != null) auctions.save();
    }

    // ---------- storage ----------

    private void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : yaml.getKeys(false)) {
            try {
                balances.put(UUID.fromString(key), yaml.getLong(key));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Long> e : balances.entrySet()) {
            yaml.set(e.getKey().toString(), e.getValue());
        }
        try {
            getDataFolder().mkdirs();
            yaml.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save balances: " + ex.getMessage());
        }
    }

    // ---------- economy API ----------

    public long getBalance(UUID id) {
        return balances.getOrDefault(id, startingBalance);
    }

    public synchronized void setBalance(UUID id, long amount) {
        balances.put(id, Math.max(0, amount));
    }

    public synchronized void deposit(UUID id, long amount) {
        setBalance(id, getBalance(id) + amount);
    }

    public synchronized boolean withdraw(UUID id, long amount) {
        long bal = getBalance(id);
        if (bal < amount) return false;
        setBalance(id, bal - amount);
        return true;
    }

    // ---------- events ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        balances.putIfAbsent(event.getPlayer().getUniqueId(), startingBalance);
    }

    // ---------- helpers ----------

    public String msg(String text) {
        return ChatColor.GOLD + "[Economy] " + ChatColor.YELLOW + text;
    }

    /** Formats 1500 -> $1.5K, 2000000 -> $2M, 1000000000 -> $1B */
    public static String format(long amount) {
        if (amount >= 1_000_000_000L) return "$" + trim(amount / 1_000_000_000.0) + "B";
        if (amount >= 1_000_000L) return "$" + trim(amount / 1_000_000.0) + "M";
        if (amount >= 1_000L) return "$" + trim(amount / 1_000.0) + "K";
        return "$" + amount;
    }

    private static String trim(double d) {
        String s = String.format(Locale.US, "%.2f", d);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    /** Parses 500, 1,500, 5k, 2.5m, 1b. Returns -1 if invalid. */
    public long parseAmount(String input) {
        try {
            String s = input.toLowerCase(Locale.ROOT).replace(",", "").trim();
            double mult = 1;
            if (s.endsWith("k")) { mult = 1_000; s = s.substring(0, s.length() - 1); }
            else if (s.endsWith("m")) { mult = 1_000_000; s = s.substring(0, s.length() - 1); }
            else if (s.endsWith("b")) { mult = 1_000_000_000; s = s.substring(0, s.length() - 1); }
            double value = Double.parseDouble(s) * mult;
            if (Double.isNaN(value) || Double.isInfinite(value) || value < 1 || value > 1_000_000_000_000_000L) return -1;
            return (long) value;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private long priceOf(Material material) {
        return getConfig().getLong("sell-prices." + material.name(), 0);
    }

    // ---------- commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "balance" -> handleBalance(sender, args);
            case "pay" -> handlePay(sender, args);
            case "baltop" -> handleBaltop(sender);
            case "sell" -> handleSell(sender, args);
            case "worth" -> handleWorth(sender);
            case "eco" -> handleEco(sender, args);
            case "ah" -> {
                if (sender instanceof Player p) auctions.handleCommand(p, args);
                else sender.sendMessage("Players only.");
            }
            case "shop" -> {
                if (sender instanceof Player p) shop.open(p, 0);
                else sender.sendMessage("Players only.");
            }
            case "sidebar" -> {
                if (sender instanceof Player p) sidebar.toggle(p);
                else sender.sendMessage("Players only.");
            }
            default -> { return false; }
        }
        return true;
    }

    private void handleBalance(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Console must specify a player.");
                return;
            }
            sender.sendMessage(msg("Balance: " + ChatColor.GREEN + format(getBalance(p.getUniqueId()))));
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null) {
            sender.sendMessage(msg("Player not found."));
            return;
        }
        sender.sendMessage(msg(target.getName() + "'s balance: " + ChatColor.GREEN + format(getBalance(target.getUniqueId()))));
    }

    private void handlePay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return;
        }
        if (args.length != 2) {
            p.sendMessage(msg("Usage: /pay <player> <amount>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            p.sendMessage(msg("That player is not online."));
            return;
        }
        if (target.equals(p)) {
            p.sendMessage(msg("You can't pay yourself."));
            return;
        }
        long amount = parseAmount(args[1]);
        if (amount < 1) {
            p.sendMessage(msg("Invalid amount. Examples: 500, 5k, 2.5m"));
            return;
        }
        if (!withdraw(p.getUniqueId(), amount)) {
            p.sendMessage(msg("You don't have enough money."));
            return;
        }
        deposit(target.getUniqueId(), amount);
        p.sendMessage(msg("You paid " + target.getName() + " " + ChatColor.GREEN + format(amount)));
        target.sendMessage(msg(p.getName() + " paid you " + ChatColor.GREEN + format(amount)));
        donations.onPay(p, target, amount);
    }

    private void handleBaltop(CommandSender sender) {
        List<Map.Entry<UUID, Long>> sorted = new ArrayList<>(balances.entrySet());
        sorted.sort(Map.Entry.<UUID, Long>comparingByValue(Comparator.reverseOrder()));
        sender.sendMessage(ChatColor.GOLD + "=== Richest Players ===");
        int rank = 1;
        for (Map.Entry<UUID, Long> e : sorted) {
            if (rank > 10) break;
            String name = Bukkit.getOfflinePlayer(e.getKey()).getName();
            if (name == null) name = "Unknown";
            sender.sendMessage(ChatColor.YELLOW + "#" + rank + " " + ChatColor.WHITE + name
                    + ChatColor.GRAY + " - " + ChatColor.GREEN + format(e.getValue()));
            rank++;
        }
    }

    private void handleWorth(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        long price = priceOf(hand.getType());
        if (hand.getType() == Material.AIR || price <= 0) {
            p.sendMessage(msg("That item can't be sold."));
            return;
        }
        p.sendMessage(msg(hand.getType().name() + " sells for " + ChatColor.GREEN + format(price)
                + ChatColor.YELLOW + " each (stack of " + hand.getAmount() + " = "
                + ChatColor.GREEN + format(price * hand.getAmount()) + ChatColor.YELLOW + ")."));
    }

    private void handleSell(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return;
        }
        if (args.length != 1 || !(args[0].equalsIgnoreCase("hand") || args[0].equalsIgnoreCase("all"))) {
            p.sendMessage(msg("Usage: /sell <hand|all>"));
            return;
        }
        PlayerInventory inv = p.getInventory();
        long total = 0;

        if (args[0].equalsIgnoreCase("hand")) {
            ItemStack hand = inv.getItemInMainHand();
            long price = priceOf(hand.getType());
            if (hand.getType() == Material.AIR || price <= 0) {
                p.sendMessage(msg("That item can't be sold."));
                return;
            }
            total = price * hand.getAmount();
            inv.setItemInMainHand(null);
        } else {
            ItemStack[] contents = inv.getStorageContents();
            for (int i = 0; i < contents.length; i++) {
                ItemStack item = contents[i];
                if (item == null || item.getType() == Material.AIR) continue;
                long price = priceOf(item.getType());
                if (price <= 0) continue;
                total += price * item.getAmount();
                contents[i] = null;
            }
            inv.setStorageContents(contents);
        }

        if (total <= 0) {
            p.sendMessage(msg("Nothing sellable found."));
            return;
        }
        deposit(p.getUniqueId(), total);
        p.sendMessage(msg("Sold for " + ChatColor.GREEN + format(total)
                + ChatColor.YELLOW + ". New balance: " + ChatColor.GREEN + format(getBalance(p.getUniqueId()))));
    }

    private void handleEco(CommandSender sender, String[] args) {
        if (!sender.hasPermission("donuteconomy.admin")) {
            sender.sendMessage(msg("No permission."));
            return;
        }
        if (args.length != 3) {
            sender.sendMessage(msg("Usage: /eco <give|take|set> <player> <amount>"));
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[1]);
        if (target == null) {
            sender.sendMessage(msg("Player not found."));
            return;
        }
        long amount = parseAmount(args[2]);
        if (amount < 1) {
            sender.sendMessage(msg("Invalid amount."));
            return;
        }
        UUID id = target.getUniqueId();
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> deposit(id, amount);
            case "take" -> setBalance(id, getBalance(id) - amount);
            case "set" -> setBalance(id, amount);
            default -> {
                sender.sendMessage(msg("Usage: /eco <give|take|set> <player> <amount>"));
                return;
            }
        }
        sender.sendMessage(msg(target.getName() + " now has " + ChatColor.GREEN + format(getBalance(id))));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if (name.equals("sell") && args.length == 1) {
            out.addAll(List.of("hand", "all"));
        } else if (name.equals("ah") && args.length == 1) {
            out.addAll(List.of("sell", "cancel", "mine"));
        } else if (name.equals("eco") && args.length == 1) {
            out.addAll(List.of("give", "take", "set"));
        } else if ((name.equals("pay") && args.length == 1) || (name.equals("eco") && args.length == 2)
                || (name.equals("balance") && args.length == 1)) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String last = args.length > 0 ? args[args.length - 1].toLowerCase(Locale.ROOT) : "";
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
