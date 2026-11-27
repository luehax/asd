package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AuctionHouse implements Listener {

    private static final int PAGE_SIZE = 45;

    private static final class Listing {
        final int id;
        final UUID seller;
        final String sellerName;
        final ItemStack item;
        final long price;

        Listing(int id, UUID seller, String sellerName, ItemStack item, long price) {
            this.id = id;
            this.seller = seller;
            this.sellerName = sellerName;
            this.item = item;
            this.price = price;
        }
    }

    private static final class AhHolder implements InventoryHolder {
        final int page;
        final Map<Integer, Integer> slotToId = new HashMap<>();
        Inventory inv;

        AhHolder(int page) {
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final EconomyPlugin plugin;
    private final Map<Integer, Listing> listings = new LinkedHashMap<>();
    private final File file;
    private int nextId = 1;

    public AuctionHouse(EconomyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "auctions.yml");
        load();
    }

    // ---------- storage ----------

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        nextId = yaml.getInt("next-id", 1);
        ConfigurationSection sec = yaml.getConfigurationSection("listings");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            try {
                ConfigurationSection s = sec.getConfigurationSection(key);
                ItemStack item = s.getItemStack("item");
                if (item == null) continue;
                int id = Integer.parseInt(key);
                listings.put(id, new Listing(id, UUID.fromString(s.getString("seller")),
                        s.getString("seller-name", "Unknown"), item, s.getLong("price")));
            } catch (Exception ignored) {
            }
        }
    }

    public synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("next-id", nextId);
        for (Listing l : listings.values()) {
            String base = "listings." + l.id;
            yaml.set(base + ".seller", l.seller.toString());
            yaml.set(base + ".seller-name", l.sellerName);
            yaml.set(base + ".price", l.price);
            yaml.set(base + ".item", l.item);
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save auctions: " + ex.getMessage());
        }
    }

    // ---------- commands ----------

    public void handleCommand(Player p, String[] args) {
        if (args.length == 0) {
            open(p, 0);
            return;
        }
        switch (args[0].toLowerCase()) {
            case "sell" -> sell(p, args);
            case "cancel" -> cancel(p, args);
            case "mine" -> mine(p);
            default -> p.sendMessage(plugin.msg("Usage: /ah, /ah sell <price>, /ah mine, /ah cancel <id>"));
        }
    }

    private void sell(Player p, String[] args) {
        if (args.length != 2) {
            p.sendMessage(plugin.msg("Usage: /ah sell <price>  (sells the whole stack in your hand)"));
            return;
        }
        long price = plugin.parseAmount(args[1]);
        if (price < 1) {
            p.sendMessage(plugin.msg("Invalid price. Examples: 500, 5k, 2.5m"));
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType() == Material.AIR) {
            p.sendMessage(plugin.msg("Hold the item you want to sell."));
            return;
        }
        int max = plugin.getConfig().getInt("auction.max-listings", 10);
        long owned = listings.values().stream().filter(l -> l.seller.equals(p.getUniqueId())).count();
        if (owned >= max) {
            p.sendMessage(plugin.msg("You can only have " + max + " listings at once."));
            return;
        }
        Listing l = new Listing(nextId++, p.getUniqueId(), p.getName(), hand.clone(), price);
        listings.put(l.id, l);
        p.getInventory().setItemInMainHand(null);
        save();
        p.sendMessage(plugin.msg("Listed " + hand.getAmount() + "x " + hand.getType().name()
                + " for " + EconomyPlugin.format(price) + " (ID " + l.id + ")."));
    }

    private void cancel(Player p, String[] args) {
        if (args.length != 2) {
            p.sendMessage(plugin.msg("Usage: /ah cancel <id>"));
            return;
        }
        int id;
        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            p.sendMessage(plugin.msg("Invalid ID."));
            return;
        }
        Listing l = listings.get(id);
        if (l == null) {
            p.sendMessage(plugin.msg("No listing with that ID."));
            return;
        }
        if (!l.seller.equals(p.getUniqueId()) && !p.hasPermission("donuteconomy.admin")) {
            p.sendMessage(plugin.msg("That's not your listing."));
            return;
        }
        listings.remove(id);
        giveItem(p, l.item);
        save();
        p.sendMessage(plugin.msg("Listing " + id + " cancelled and the item returned."));
    }

    private void mine(Player p) {
        boolean any = false;
        for (Listing l : listings.values()) {
            if (!l.seller.equals(p.getUniqueId())) continue;
            any = true;
            p.sendMessage(plugin.msg("ID " + l.id + ": " + l.item.getAmount() + "x " + l.item.getType().name()
                    + " for " + EconomyPlugin.format(l.price)));
        }
        if (!any) p.sendMessage(plugin.msg("You have no active listings."));
    }

    // ---------- GUI ----------

    public void open(Player p, int page) {
        List<Listing> all = new ArrayList<>(listings.values());
        all.sort(Comparator.comparingInt((Listing l) -> l.id).reversed());
        int pages = Math.max(1, (int) Math.ceil(all.size() / (double) PAGE_SIZE));
        page = Math.max(0, Math.min(page, pages - 1));

        AhHolder holder = new AhHolder(page);
        Inventory inv = Bukkit.createInventory(holder, 54,
                Component.text("Auction House - Page " + (page + 1) + "/" + pages));
        holder.inv = inv;

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < all.size(); i++) {
            Listing l = all.get(start + i);
            ItemStack display = l.item.clone();
            ItemMeta meta = display.getItemMeta();
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Component.empty());
            lore.add(line("Price: ", EconomyPlugin.format(l.price), NamedTextColor.GREEN));
            lore.add(line("Seller: ", l.sellerName, NamedTextColor.WHITE));
            lore.add(line("ID: ", String.valueOf(l.id), NamedTextColor.DARK_GRAY));
            lore.add(Component.text("Click to buy", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            display.setItemMeta(meta);
            inv.setItem(i, display);
            holder.slotToId.put(i, l.id);
        }

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = 45; s < 54; s++) inv.setItem(s, filler);
        if (page > 0) inv.setItem(45, named(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        if (page < pages - 1) inv.setItem(53, named(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        inv.setItem(49, named(Material.GOLD_INGOT,
                "Balance: " + EconomyPlugin.format(plugin.getBalance(p.getUniqueId())), NamedTextColor.GOLD));

        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof AhHolder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getInventory()) return;

        int slot = e.getRawSlot();
        if (slot == 45 && h.page > 0) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page - 1));
            return;
        }
        if (slot == 53) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page + 1));
            return;
        }
        Integer id = h.slotToId.get(slot);
        if (id != null) {
            buy(p, id);
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof AhHolder) e.setCancelled(true);
    }

    private void buy(Player p, int id) {
        Listing l = listings.get(id);
        if (l == null) {
            p.sendMessage(plugin.msg("That item was already sold or removed."));
            return;
        }
        if (l.seller.equals(p.getUniqueId())) {
            p.sendMessage(plugin.msg("That's your own listing. Use /ah cancel " + id + " to take it back."));
            return;
        }
        if (!plugin.withdraw(p.getUniqueId(), l.price)) {
            p.sendMessage(plugin.msg("You don't have enough money."));
            return;
        }
        listings.remove(id);

        double tax = plugin.getConfig().getDouble("auction.tax-percent", 5.0);
        long payout = l.price - (long) Math.floor(l.price * tax / 100.0);
        plugin.deposit(l.seller, payout);
        giveItem(p, l.item);
        save();

        p.sendMessage(plugin.msg("Bought " + l.item.getAmount() + "x " + l.item.getType().name()
                + " for " + EconomyPlugin.format(l.price) + "."));
        Player seller = Bukkit.getPlayer(l.seller);
        if (seller != null) {
            seller.sendMessage(plugin.msg(p.getName() + " bought your " + l.item.getType().name()
                    + ". You received " + EconomyPlugin.format(payout) + " after " + tax + "% tax."));
        }
    }

    // ---------- helpers ----------

    private void giveItem(Player p, ItemStack item) {
        Map<Integer, ItemStack> leftover = p.getInventory().addItem(item.clone());
        for (ItemStack extra : leftover.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), extra);
        }
    }

    private Component line(String label, String value, NamedTextColor valueColor) {
        return Component.text(label, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)
                .append(Component.text(value, valueColor).decoration(TextDecoration.ITALIC, false));
    }

    private ItemStack named(Material m, String name, NamedTextColor color) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }
}
