package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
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
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.*;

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
        final boolean mine;
        final String filter;
        final Map<Integer, Integer> slotToId = new HashMap<>();
        Inventory inv;

        AhHolder(int page, boolean mine, String filter) {
            this.page = page;
            this.mine = mine;
            this.filter = filter;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final class SellBuilderHolder implements InventoryHolder {
        ItemStack stagedItem;
        long price;
        Inventory inv;

        SellBuilderHolder(ItemStack stagedItem, long price) {
            this.stagedItem = stagedItem;
            this.price = price;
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

    private int getMaxListingsFor(UUID uuid) {
        Plugin ranks = Bukkit.getPluginManager().getPlugin("StrudsRanks");
        if (ranks != null && ranks.isEnabled()) {
            try {
                Method m = ranks.getClass().getMethod("getMaxAuctions", UUID.class);
                Object res = m.invoke(ranks, uuid);
                if (res instanceof Integer max && max > 0) return max;
            } catch (Exception ignored) {}
        }
        return plugin.getConfig().getInt("auction.max-listings", 10);
    }

    // ---------- commands & tab completion ----------

    public void handleCommand(Player p, String[] args) {
        if (args.length == 0) {
            open(p, 0, false, "");
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "sell" -> {
                if (args.length == 1) {
                    openSellBuilder(p, p.getInventory().getItemInMainHand());
                } else {
                    sell(p, args);
                }
            }
            case "cancel" -> cancel(p, args);
            case "mine" -> open(p, 0, true, "");
            default -> {
                // Any other argument (e.g. "/ah crafting table" or "/ah diamond sword") opens filtered AH
                String query = String.join(" ", args).trim();
                open(p, 0, false, query);
            }
        }
    }

    public List<String> tab(String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(List.of("sell", "mine", "cancel"));
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (Material m : Material.values()) {
                if (out.size() >= 45) break;
                if (m.name().startsWith("LEGACY_") || m.isAir() || !m.isItem()) continue;
                String name = m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
                if (name.startsWith(prefix) || m.name().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    private void sell(Player p, String[] args) {
        if (args.length != 2) {
            openSellBuilder(p, p.getInventory().getItemInMainHand());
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
        if (!createListingFromHand(p, price)) return;
    }

    private boolean createListingFromHand(Player p, long price) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType() == Material.AIR) {
            p.sendMessage(plugin.msg("Hold the item you want to list in your main hand."));
            return false;
        }
        int max = getMaxListingsFor(p.getUniqueId());
        long owned = listings.values().stream().filter(l -> l.seller.equals(p.getUniqueId())).count();
        if (owned >= max) {
            p.sendMessage(plugin.msg("You can only have " + max + " listings at once."));
            return false;
        }

        ItemStack listedItem = hand.clone();
        Listing l = new Listing(nextId++, p.getUniqueId(), p.getName(), listedItem, price);
        listings.put(l.id, l);
        p.getInventory().setItemInMainHand(null);
        save();

        // Active inflation: listing items above shop price nudges shop price upward
        if (!listedItem.hasItemMeta()) {
            plugin.getPrices().recordMarketActivity(listedItem.getType(), price / (double) listedItem.getAmount(), 0.35);
        }

        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
        p.sendMessage(plugin.msg("Listed " + listedItem.getAmount() + "x " + pretty(listedItem.getType().name())
                + " for " + EconomyPlugin.format(price) + " (ID " + l.id + ")."));
        return true;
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

    // ---------- MAIN & SEARCHED AUCTION GUI ----------

    public void open(Player p, int page) {
        open(p, page, false, "");
    }

    public void open(Player p, int page, boolean mine) {
        open(p, page, mine, "");
    }

    public void open(Player p, int page, boolean mine, String filter) {
        String cleanFilter = (filter == null) ? "" : filter.trim();
        String normFilter = cleanFilter.toLowerCase(Locale.ROOT).replace('_', ' ');

        List<Listing> all = new ArrayList<>();
        for (Listing l : listings.values()) {
            if (mine && !l.seller.equals(p.getUniqueId())) continue;
            if (!normFilter.isEmpty()) {
                String matName = l.item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
                if (!matName.contains(normFilter)) continue;
            }
            all.add(l);
        }

        // Most recently listed first
        all.sort(Comparator.comparingInt((Listing l) -> l.id).reversed());
        int pages = Math.max(1, (int) Math.ceil(all.size() / (double) PAGE_SIZE));
        page = Math.max(0, Math.min(page, pages - 1));

        AhHolder holder = new AhHolder(page, mine, cleanFilter);
        String header = mine ? "Your Listings"
                : (!cleanFilter.isEmpty() ? "AH Search: " + cleanFilter : "Auction House");
        Inventory inv = Bukkit.createInventory(holder, 54,
                Component.text(header + " - Page " + (page + 1) + "/" + pages));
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
            boolean own = l.seller.equals(p.getUniqueId());
            lore.add(Component.text(own ? "Your listing - click to remove" : "Click to buy",
                    own ? NamedTextColor.RED : NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            display.setItemMeta(meta);
            inv.setItem(i, display);
            holder.slotToId.put(i, l.id);
        }

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = 45; s < 54; s++) inv.setItem(s, filler);
        if (page > 0) inv.setItem(45, named(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        if (page < pages - 1) inv.setItem(53, named(Material.ARROW, "Next page", NamedTextColor.YELLOW));

        inv.setItem(47, named(mine ? Material.BARREL : Material.CHEST,
                mine ? "Back to all listings" : "Your listings", NamedTextColor.AQUA));

        if (!cleanFilter.isEmpty()) {
            inv.setItem(48, named(Material.BARRIER, "Clear Search (" + cleanFilter + ")", NamedTextColor.RED));
        }

        inv.setItem(49, named(Material.GOLD_INGOT,
                "Balance: " + EconomyPlugin.format(plugin.getBalance(p.getUniqueId())), NamedTextColor.GOLD));

        ItemStack sellBtn = named(Material.EMERALD, "Sell item in hand (GUI)", NamedTextColor.GREEN);
        ItemMeta sm = sellBtn.getItemMeta();
        sm.lore(List.of(Component.text("Click to open the price builder GUI", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        sellBtn.setItemMeta(sm);
        inv.setItem(51, sellBtn);

        p.openInventory(inv);
    }

    // ---------- ZERO-CHAT-TYPING SELL GUI ----------

    public void openSellBuilder(Player p, ItemStack itemToSell) {
        if (itemToSell == null || itemToSell.getType() == Material.AIR) {
            p.sendMessage(plugin.msg("Hold the item you want to sell in your main hand first!"));
            return;
        }
        long suggested = Math.max(10L, Math.round(plugin.getPrices().buyUnit(itemToSell.getType()) * itemToSell.getAmount()));
        SellBuilderHolder holder = new SellBuilderHolder(itemToSell.clone(), suggested);
        Inventory inv = Bukkit.createInventory(holder, 36, Component.text("List Item on Auction House"));
        holder.inv = inv;
        renderSellBuilder(p, holder);
        p.openInventory(inv);
    }

    private void renderSellBuilder(Player p, SellBuilderHolder h) {
        ItemStack filler = named(Material.BLACK_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int i = 0; i < 36; i++) h.inv.setItem(i, filler);

        // Center preview of item being sold
        ItemStack preview = h.stagedItem.clone();
        ItemMeta pm = preview.getItemMeta();
        pm.lore(List.of(
                line("Listing Price: ", EconomyPlugin.format(h.price), NamedTextColor.GREEN),
                line("Shop Value: ", EconomyPlugin.format(plugin.getPrices().buyUnit(h.stagedItem.getType()) * h.stagedItem.getAmount()), NamedTextColor.GRAY)
        ));
        preview.setItemMeta(pm);
        h.inv.setItem(13, preview);

        // Subtract buttons (Left side)
        h.inv.setItem(9, named(Material.RED_STAINED_GLASS_PANE, "-$10,000", NamedTextColor.RED));
        h.inv.setItem(10, named(Material.RED_STAINED_GLASS_PANE, "-$1,000", NamedTextColor.RED));
        h.inv.setItem(11, named(Material.RED_STAINED_GLASS_PANE, "-$100", NamedTextColor.RED));
        h.inv.setItem(12, named(Material.ORANGE_STAINED_GLASS_PANE, "Half Price (/2)", NamedTextColor.GOLD));

        // Add buttons (Right side)
        h.inv.setItem(14, named(Material.LIME_STAINED_GLASS_PANE, "Double Price (x2)", NamedTextColor.GREEN));
        h.inv.setItem(15, named(Material.LIME_STAINED_GLASS_PANE, "+$100", NamedTextColor.GREEN));
        h.inv.setItem(16, named(Material.LIME_STAINED_GLASS_PANE, "+$1,000", NamedTextColor.GREEN));
        h.inv.setItem(17, named(Material.LIME_STAINED_GLASS_PANE, "+$10,000", NamedTextColor.GREEN));

        // Big jump buttons on bottom row
        h.inv.setItem(28, named(Material.LIME_DYE, "+$100,000", NamedTextColor.GREEN));
        h.inv.setItem(29, named(Material.EMERALD, "+$1,000,000", NamedTextColor.GREEN));

        // Cancel & Confirm
        h.inv.setItem(31, named(Material.BARRIER, "Cancel", NamedTextColor.RED));
        ItemStack confirm = named(Material.EMERALD_BLOCK, "CONFIRM LISTING (" + EconomyPlugin.format(h.price) + ")", NamedTextColor.GREEN);
        h.inv.setItem(33, confirm);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;

        if (e.getInventory().getHolder() instanceof SellBuilderHolder sh) {
            e.setCancelled(true);
            if (e.getClickedInventory() != e.getInventory()) return;
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
            switch (e.getRawSlot()) {
                case 9 -> sh.price = Math.max(1, sh.price - 10_000);
                case 10 -> sh.price = Math.max(1, sh.price - 1_000);
                case 11 -> sh.price = Math.max(1, sh.price - 100);
                case 12 -> sh.price = Math.max(1, sh.price / 2);
                case 14 -> sh.price = Math.min(1_000_000_000_000L, sh.price * 2);
                case 15 -> sh.price += 100;
                case 16 -> sh.price += 1_000;
                case 17 -> sh.price += 10_000;
                case 28 -> sh.price += 100_000;
                case 29 -> sh.price += 1_000_000;
                case 31 -> {
                    Bukkit.getScheduler().runTask(plugin, () -> open(p, 0, false, ""));
                    return;
                }
                case 33 -> {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        p.closeInventory();
                        if (createListingFromHand(p, sh.price)) {
                            open(p, 0, false, "");
                        }
                    });
                    return;
                }
            }
            renderSellBuilder(p, sh);
            return;
        }

        if (!(e.getInventory().getHolder() instanceof AhHolder h)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getInventory()) return;

        int slot = e.getRawSlot();
        if (slot == 45 && h.page > 0) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page - 1, h.mine, h.filter));
            return;
        }
        if (slot == 53) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page + 1, h.mine, h.filter));
            return;
        }
        if (slot == 47) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, 0, !h.mine, ""));
            return;
        }
        if (slot == 48 && !h.filter.isEmpty()) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, 0, false, ""));
            return;
        }
        if (slot == 51) {
            Bukkit.getScheduler().runTask(plugin, () -> openSellBuilder(p, p.getInventory().getItemInMainHand()));
            return;
        }
        Integer id = h.slotToId.get(slot);
        if (id != null) {
            Listing clicked = listings.get(id);
            if (clicked != null && clicked.seller.equals(p.getUniqueId())) removeOwn(p, id);
            else buy(p, id);
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page, h.mine, h.filter));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof AhHolder || e.getInventory().getHolder() instanceof SellBuilderHolder) {
            e.setCancelled(true);
        }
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

        double tax = plugin.getConfig().getDouble("auction.sale-tax-percent", 0.0);
        long payout = l.price - (long) Math.floor(l.price * tax / 100.0);
        plugin.deposit(l.seller, payout);
        giveItem(p, l.item);
        save();
        if (!l.item.hasItemMeta()) {
            plugin.getPrices().recordSale(l.item.getType(), l.price / (double) l.item.getAmount());
        }

        p.sendMessage(plugin.msg("Bought " + l.item.getAmount() + "x " + pretty(l.item.getType().name())
                + " for " + EconomyPlugin.format(l.price) + "."));
        Player seller = Bukkit.getPlayer(l.seller);
        if (seller != null) {
            seller.sendMessage(plugin.msg(p.getName() + " bought your " + pretty(l.item.getType().name())
                    + ". You received " + EconomyPlugin.format(payout) + (tax > 0 ? " after " + tax + "% tax." : ".")));
        }
    }

    private void removeOwn(Player p, int id) {
        Listing l = listings.remove(id);
        if (l == null) return;
        giveItem(p, l.item);
        save();
        p.sendMessage(plugin.msg("Listing " + id + " removed and the item returned to you."));
    }

    public Double medianUnitPrice(Material m) {
        List<Double> unitPrices = new ArrayList<>();
        for (Listing l : listings.values()) {
            if (l.item.getType() != m || l.item.hasItemMeta()) continue;
            unitPrices.add(l.price / (double) l.item.getAmount());
        }
        if (unitPrices.isEmpty()) return null;
        unitPrices.sort(Double::compare);
        return unitPrices.get(unitPrices.size() / 2);
    }

    private void giveItem(Player p, ItemStack item) {
        Map<Integer, ItemStack> leftover = p.getInventory().addItem(item.clone());
        for (ItemStack extra : leftover.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), extra);
        }
    }

    private String pretty(String raw) {
        StringBuilder sb = new StringBuilder();
        for (String part : raw.toLowerCase(Locale.ROOT).split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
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
