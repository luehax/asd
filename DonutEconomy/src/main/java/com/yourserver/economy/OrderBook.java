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
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class OrderBook implements Listener {

    private static final int PAGE_SIZE = 45;

    private static final class Order {
        final int id;
        final UUID owner;
        final String ownerName;
        final Material material;
        final long priceEach;
        int remaining;
        int delivered;

        Order(int id, UUID owner, String ownerName, Material material, long priceEach, int remaining, int delivered) {
            this.id = id;
            this.owner = owner;
            this.ownerName = ownerName;
            this.material = material;
            this.priceEach = priceEach;
            this.remaining = remaining;
            this.delivered = delivered;
        }
    }

    private static final class OrderHolder implements InventoryHolder {
        final int page;
        final boolean mine;
        final Map<Integer, Integer> slotToId = new HashMap<>();
        Inventory inv;

        OrderHolder(int page, boolean mine) {
            this.page = page;
            this.mine = mine;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final class OrderBuilderHolder implements InventoryHolder {
        Material material;
        int amount;
        long priceEach;
        Inventory inv;

        OrderBuilderHolder(Material material, int amount, long priceEach) {
            this.material = material;
            this.amount = amount;
            this.priceEach = priceEach;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final EconomyPlugin plugin;
    private final Map<Integer, Order> orders = new LinkedHashMap<>();
    private final File file;
    private int nextId = 1;

    public OrderBook(EconomyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "orders.yml");
        load();
    }

    // ---------- storage ----------

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        nextId = yaml.getInt("next-id", 1);
        ConfigurationSection sec = yaml.getConfigurationSection("orders");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            try {
                ConfigurationSection s = sec.getConfigurationSection(key);
                Material m = Material.matchMaterial(s.getString("material", ""));
                if (m == null) continue;
                int id = Integer.parseInt(key);
                orders.put(id, new Order(id, UUID.fromString(s.getString("owner")), s.getString("owner-name", "Unknown"),
                        m, s.getLong("price-each"), s.getInt("remaining"), s.getInt("delivered")));
            } catch (Exception ignored) {
            }
        }
    }

    private synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("next-id", nextId);
        for (Order o : orders.values()) {
            String base = "orders." + o.id;
            yaml.set(base + ".owner", o.owner.toString());
            yaml.set(base + ".owner-name", o.ownerName);
            yaml.set(base + ".material", o.material.name());
            yaml.set(base + ".price-each", o.priceEach);
            yaml.set(base + ".remaining", o.remaining);
            yaml.set(base + ".delivered", o.delivered);
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save orders: " + ex.getMessage());
        }
    }

    // ---------- commands ----------

    public void handleCommand(Player p, String[] args) {
        if (args.length == 0) {
            open(p, 0, false);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create", "new" -> {
                if (args.length == 1) {
                    ItemStack hand = p.getInventory().getItemInMainHand();
                    Material startMat = (!hand.getType().isAir() && plugin.getPrices().baseValue(hand.getType()) > 0)
                            ? hand.getType() : Material.DIAMOND;
                    openOrderBuilder(p, startMat);
                } else {
                    create(p, args);
                }
            }
            case "mine" -> open(p, 0, true);
            case "cancel" -> cancelCommand(p, args);
            default -> p.sendMessage(plugin.msg("Usage: /orders, /orders create, /orders mine, /orders cancel <id>"));
        }
    }

    public List<String> tab(String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(List.of("create", "mine", "cancel"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("create")) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            for (Material m : Material.values()) {
                if (out.size() >= 40) break;
                if (m.name().startsWith("LEGACY_") || m.isAir() || !m.isItem()) continue;
                String n = m.name().toLowerCase(Locale.ROOT);
                if (n.startsWith(prefix)) out.add(n);
            }
        }
        return out;
    }

    private void create(Player p, String[] args) {
        if (args.length != 4) {
            openOrderBuilder(p, Material.DIAMOND);
            return;
        }
        Material m = Material.matchMaterial(args[1]);
        if (m == null || m.isAir() || !m.isItem() || plugin.getPrices().baseValue(m) <= 0) {
            p.sendMessage(plugin.msg("I don't know an item called " + args[1] + "."));
            return;
        }
        long amount = plugin.parseAmount(args[2]);
        long price = plugin.parseAmount(args[3]);
        placeOrder(p, m, (int) amount, price);
    }

    private boolean placeOrder(Player p, Material m, int amount, long price) {
        long maxAmount = plugin.getConfig().getLong("orders.max-amount", 100000);
        if (amount < 1 || amount > maxAmount || price < 1) {
            p.sendMessage(plugin.msg("Amount must be 1 to " + maxAmount + " and the price at least $1."));
            return false;
        }
        int maxOrders = plugin.getConfig().getInt("orders.max-per-player", 10);
        long owned = orders.values().stream().filter(o -> o.owner.equals(p.getUniqueId())).count();
        if (owned >= maxOrders) {
            p.sendMessage(plugin.msg("You can only have " + maxOrders + " orders at once."));
            return false;
        }
        long cost;
        try {
            cost = Math.multiplyExact((long) amount, price);
        } catch (ArithmeticException ex) {
            p.sendMessage(plugin.msg("That order is too big."));
            return false;
        }
        if (!plugin.withdraw(p.getUniqueId(), cost)) {
            p.sendMessage(plugin.msg("You need " + EconomyPlugin.format(cost) + " to place that order."));
            return false;
        }
        Order o = new Order(nextId++, p.getUniqueId(), p.getName(), m, price, amount, 0);
        orders.put(o.id, o);
        save();

        // Active inflation: buy orders placed above current shop price push shop price up
        plugin.getPrices().recordMarketActivity(m, price, 0.35);

        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
        p.sendMessage(plugin.msg("Order #" + o.id + " placed: " + amount + "x " + m.name() + " at "
                + EconomyPlugin.format(price) + " each. " + EconomyPlugin.format(cost) + " is held until filled or cancelled."));
        return true;
    }

    private void cancelCommand(Player p, String[] args) {
        if (args.length != 2) {
            p.sendMessage(plugin.msg("Usage: /orders cancel <id>"));
            return;
        }
        int id;
        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            p.sendMessage(plugin.msg("Invalid ID."));
            return;
        }
        Order o = orders.get(id);
        if (o == null || !o.owner.equals(p.getUniqueId())) {
            p.sendMessage(plugin.msg("You don't have an order with that ID."));
            return;
        }
        cancel(p, o);
    }

    // ---------- GUI ----------

    public void open(Player p, int page, boolean mine) {
        List<Order> list = new ArrayList<>();
        for (Order o : orders.values()) {
            if (mine ? o.owner.equals(p.getUniqueId()) : o.remaining > 0) list.add(o);
        }
        if (mine) list.sort((a, b) -> Integer.compare(b.id, a.id));
        else list.sort((a, b) -> a.priceEach != b.priceEach ? Long.compare(b.priceEach, a.priceEach) : Integer.compare(a.id, b.id));

        int pages = Math.max(1, (int) Math.ceil(list.size() / (double) PAGE_SIZE));
        page = Math.max(0, Math.min(page, pages - 1));

        OrderHolder holder = new OrderHolder(page, mine);
        Inventory inv = Bukkit.createInventory(holder, 54,
                Component.text((mine ? "Your Orders" : "Orders") + " - Page " + (page + 1) + "/" + pages));
        holder.inv = inv;

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < list.size(); i++) {
            Order o = list.get(start + i);
            boolean own = o.owner.equals(p.getUniqueId());
            ItemStack display = new ItemStack(o.material, Math.max(1, Math.min(o.material.getMaxStackSize(), o.remaining)));
            ItemMeta meta = display.getItemMeta();
            List<Component> lore = new ArrayList<>();
            lore.add(line("Wants: " + o.remaining + " more", NamedTextColor.YELLOW));
            lore.add(line("Pays: " + EconomyPlugin.format(o.priceEach) + " each", NamedTextColor.GREEN));
            lore.add(line("Buyer: " + o.ownerName, NamedTextColor.GRAY));
            lore.add(line("ID: " + o.id, NamedTextColor.DARK_GRAY));
            lore.add(Component.empty());
            if (own) {
                lore.add(line("Delivered so far: " + o.delivered, NamedTextColor.AQUA));
                lore.add(line("Click: collect delivered items", NamedTextColor.YELLOW));
                lore.add(line("Shift-click: cancel and get a refund", NamedTextColor.RED));
            } else {
                lore.add(line("You have " + countPlain(p, o.material) + " plain " + o.material.name(), NamedTextColor.GRAY));
                lore.add(line("Click to fill this order", NamedTextColor.YELLOW));
            }
            meta.lore(lore);
            display.setItemMeta(meta);
            inv.setItem(i, display);
            holder.slotToId.put(i, o.id);
        }

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = PAGE_SIZE; s < 54; s++) inv.setItem(s, filler);
        if (page > 0) inv.setItem(45, named(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        inv.setItem(47, named(mine ? Material.BARREL : Material.CHEST,
                mine ? "Back to all orders" : "Your orders", NamedTextColor.AQUA));

        ItemStack createBtn = new ItemStack(Material.EMERALD_BLOCK);
        ItemMeta hm = createBtn.getItemMeta();
        hm.displayName(line("+ Place New Order (GUI)", NamedTextColor.GREEN));
        hm.lore(List.of(
                line("Click to choose item, quantity & price in GUI!", NamedTextColor.YELLOW),
                line("Tip: Hold an item first or click any item inside", NamedTextColor.GRAY),
                line("your inventory while in the builder!", NamedTextColor.GRAY)));
        createBtn.setItemMeta(hm);
        inv.setItem(49, createBtn);

        if (page < pages - 1) inv.setItem(53, named(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        p.openInventory(inv);
    }

    // ---------- ZERO-CHAT-TYPING ORDER BUILDER GUI ----------

    public void openOrderBuilder(Player p, Material initialMat) {
        long defaultPrice = Math.max(5L, plugin.getPrices().buyUnit(initialMat));
        OrderBuilderHolder holder = new OrderBuilderHolder(initialMat, 64, defaultPrice);
        Inventory inv = Bukkit.createInventory(holder, 45, Component.text("Create Buy Order"));
        holder.inv = inv;
        renderOrderBuilder(p, holder);
        p.openInventory(inv);
    }

    private void renderOrderBuilder(Player p, OrderBuilderHolder h) {
        ItemStack filler = named(Material.BLACK_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int i = 0; i < 45; i++) h.inv.setItem(i, filler);

        long totalCost = (long) h.amount * h.priceEach;

        // Top Center: Selected Item Preview (clicking any item in bottom player inventory switches the item!)
        ItemStack preview = new ItemStack(h.material, Math.min(64, h.amount));
        ItemMeta pm = preview.getItemMeta();
        pm.lore(List.of(
                line("Quantity: " + h.amount, NamedTextColor.YELLOW),
                line("Price Each: " + EconomyPlugin.format(h.priceEach), NamedTextColor.GREEN),
                line("Total Escrow: " + EconomyPlugin.format(totalCost), NamedTextColor.GOLD),
                Component.empty(),
                line("Click any item in your inventory below", NamedTextColor.AQUA),
                line("to change the ordered item!", NamedTextColor.AQUA)
        ));
        preview.setItemMeta(pm);
        h.inv.setItem(4, preview);

        // Row 2: Quantity Adjusters
        h.inv.setItem(10, named(Material.RED_STAINED_GLASS_PANE, "-64 Qty", NamedTextColor.RED));
        h.inv.setItem(11, named(Material.RED_STAINED_GLASS_PANE, "-16 Qty", NamedTextColor.RED));
        h.inv.setItem(12, named(Material.RED_STAINED_GLASS_PANE, "-1 Qty", NamedTextColor.RED));
        h.inv.setItem(13, named(Material.CHEST, "Quantity: " + h.amount, NamedTextColor.YELLOW));
        h.inv.setItem(14, named(Material.LIME_STAINED_GLASS_PANE, "+1 Qty", NamedTextColor.GREEN));
        h.inv.setItem(15, named(Material.LIME_STAINED_GLASS_PANE, "+16 Qty", NamedTextColor.GREEN));
        h.inv.setItem(16, named(Material.LIME_STAINED_GLASS_PANE, "+64 Qty", NamedTextColor.GREEN));

        // Row 3: Price Each Adjusters
        h.inv.setItem(19, named(Material.RED_STAINED_GLASS_PANE, "-$1,000 Each", NamedTextColor.RED));
        h.inv.setItem(20, named(Material.RED_STAINED_GLASS_PANE, "-$100 Each", NamedTextColor.RED));
        h.inv.setItem(21, named(Material.RED_STAINED_GLASS_PANE, "-$10 Each", NamedTextColor.RED));
        h.inv.setItem(22, named(Material.GOLD_INGOT, "Price Each: " + EconomyPlugin.format(h.priceEach), NamedTextColor.GOLD));
        h.inv.setItem(23, named(Material.LIME_STAINED_GLASS_PANE, "+$10 Each", NamedTextColor.GREEN));
        h.inv.setItem(24, named(Material.LIME_STAINED_GLASS_PANE, "+$100 Each", NamedTextColor.GREEN));
        h.inv.setItem(25, named(Material.LIME_STAINED_GLASS_PANE, "+$1,000 Each", NamedTextColor.GREEN));

        // Bottom Row: Cancel & Confirm
        h.inv.setItem(38, named(Material.BARRIER, "Cancel", NamedTextColor.RED));
        h.inv.setItem(40, named(Material.EMERALD_BLOCK, "CONFIRM ORDER (" + EconomyPlugin.format(totalCost) + ")", NamedTextColor.GREEN));
        h.inv.setItem(42, named(Material.LIME_DYE, "Double Price Each (x2)", NamedTextColor.AQUA));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;

        if (e.getInventory().getHolder() instanceof OrderBuilderHolder ob) {
            e.setCancelled(true);
            // Clicking an item in player's own inventory selects that item type for the order!
            if (e.getClickedInventory() != null && e.getClickedInventory().equals(p.getInventory())) {
                ItemStack clicked = e.getCurrentItem();
                if (clicked != null && !clicked.getType().isAir() && plugin.getPrices().baseValue(clicked.getType()) > 0) {
                    ob.material = clicked.getType();
                    ob.priceEach = Math.max(5L, plugin.getPrices().buyUnit(ob.material));
                    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.3f);
                    renderOrderBuilder(p, ob);
                }
                return;
            }
            if (e.getClickedInventory() != e.getInventory()) return;

            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
            switch (e.getRawSlot()) {
                case 10 -> ob.amount = Math.max(1, ob.amount - 64);
                case 11 -> ob.amount = Math.max(1, ob.amount - 16);
                case 12 -> ob.amount = Math.max(1, ob.amount - 1);
                case 14 -> ob.amount = Math.min(100_000, ob.amount + 1);
                case 15 -> ob.amount = Math.min(100_000, ob.amount + 16);
                case 16 -> ob.amount = Math.min(100_000, ob.amount + 64);
                case 19 -> ob.priceEach = Math.max(1, ob.priceEach - 1_000);
                case 20 -> ob.priceEach = Math.max(1, ob.priceEach - 100);
                case 21 -> ob.priceEach = Math.max(1, ob.priceEach - 10);
                case 23 -> ob.priceEach += 10;
                case 24 -> ob.priceEach += 100;
                case 25 -> ob.priceEach += 1_000;
                case 42 -> ob.priceEach = Math.min(1_000_000_000L, ob.priceEach * 2);
                case 38 -> {
                    Bukkit.getScheduler().runTask(plugin, () -> open(p, 0, false));
                    return;
                }
                case 40 -> {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        p.closeInventory();
                        if (placeOrder(p, ob.material, ob.amount, ob.priceEach)) {
                            open(p, 0, false);
                        }
                    });
                    return;
                }
            }
            renderOrderBuilder(p, ob);
            return;
        }

        if (!(e.getInventory().getHolder() instanceof OrderHolder h)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory()) return;

        int raw = e.getRawSlot();
        if (raw == 45 && h.page > 0) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page - 1, h.mine));
            return;
        }
        if (raw == 53) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page + 1, h.mine));
            return;
        }
        if (raw == 47) {
            Bukkit.getScheduler().runTask(plugin, () -> open(p, 0, !h.mine));
            return;
        }
        if (raw == 49) {
            ItemStack hand = p.getInventory().getItemInMainHand();
            Material startMat = (!hand.getType().isAir() && plugin.getPrices().baseValue(hand.getType()) > 0)
                    ? hand.getType() : Material.DIAMOND;
            Bukkit.getScheduler().runTask(plugin, () -> openOrderBuilder(p, startMat));
            return;
        }
        Integer id = h.slotToId.get(raw);
        if (id == null) return;
        Order o = orders.get(id);
        if (o == null) {
            p.sendMessage(plugin.msg("That order no longer exists."));
        } else if (o.owner.equals(p.getUniqueId())) {
            ClickType click = e.getClick();
            if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) cancel(p, o);
            else collect(p, o);
        } else {
            fill(p, o);
        }
        Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page, h.mine));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof OrderHolder || e.getInventory().getHolder() instanceof OrderBuilderHolder) {
            e.setCancelled(true);
        }
    }

    // ---------- actions ----------

    private int countPlain(Player p, Material m) {
        int have = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s != null && s.getType() == m && !s.hasItemMeta()) have += s.getAmount();
        }
        return have;
    }

    private void fill(Player p, Order o) {
        int have = countPlain(p, o.material);
        if (have < 1) {
            p.sendMessage(plugin.msg("You don't have any plain " + o.material.name() + " to give."));
            return;
        }
        int give = Math.min(have, o.remaining);

        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        int left = give;
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack s = contents[i];
            if (s == null || s.getType() != o.material || s.hasItemMeta()) continue;
            int take = Math.min(left, s.getAmount());
            left -= take;
            if (take >= s.getAmount()) contents[i] = null;
            else s.setAmount(s.getAmount() - take);
        }
        inv.setStorageContents(contents);

        long pay = (long) give * o.priceEach;
        plugin.deposit(p.getUniqueId(), pay);
        o.remaining -= give;
        o.delivered += give;
        save();

        // Active inflation: filling orders above shop price pushes shop price up
        plugin.getPrices().recordSale(o.material, o.priceEach);

        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        p.sendMessage(plugin.msg("You delivered " + give + "x " + o.material.name() + " and earned "
                + EconomyPlugin.format(pay) + "."));
        Player owner = Bukkit.getPlayer(o.owner);
        if (owner != null) {
            owner.sendMessage(plugin.msg(p.getName() + " delivered " + give + "x " + o.material.name()
                    + " to your order #" + o.id + ". Collect it with /orders mine."));
        }
    }

    private void collect(Player p, Order o) {
        if (o.delivered < 1) {
            p.sendMessage(plugin.msg("Nothing delivered to order #" + o.id + " yet."));
            return;
        }
        giveStacks(p, o.material, o.delivered);
        p.sendMessage(plugin.msg("Collected " + o.delivered + "x " + o.material.name() + "."));
        o.delivered = 0;
        if (o.remaining < 1) orders.remove(o.id);
        save();
    }

    private void cancel(Player p, Order o) {
        long refund = (long) o.remaining * o.priceEach;
        if (refund > 0) plugin.deposit(p.getUniqueId(), refund);
        if (o.delivered > 0) giveStacks(p, o.material, o.delivered);
        orders.remove(o.id);
        save();
        p.sendMessage(plugin.msg("Order #" + o.id + " cancelled. Refunded " + EconomyPlugin.format(refund)
                + (o.delivered > 0 ? " and returned " + o.delivered + " delivered items." : ".")));
    }

    private void giveStacks(Player p, Material m, int count) {
        int left = count;
        while (left > 0) {
            int n = Math.min(left, Math.max(1, m.getMaxStackSize()));
            for (ItemStack extra : p.getInventory().addItem(new ItemStack(m, n)).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), extra);
            }
            left -= n;
        }
    }

    private Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack named(Material m, String name, NamedTextColor color) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name, color));
        item.setItemMeta(meta);
        return item;
    }
}
