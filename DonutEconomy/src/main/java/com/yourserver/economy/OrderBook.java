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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /orders - players post BUY orders ("I want 500 diamonds at $150 each").
 * The money is held in escrow. Other players fill an order by handing over items and are paid instantly.
 * The buyer collects the delivered items from /orders mine.
 */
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
            case "create", "new" -> create(p, args);
            case "mine" -> open(p, 0, true);
            case "cancel" -> cancelCommand(p, args);
            default -> p.sendMessage(plugin.msg("Usage: /orders, /orders create <item> <amount> <price each>, "
                    + "/orders mine, /orders cancel <id>"));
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
            p.sendMessage(plugin.msg("Usage: /orders create <item> <amount> <price each>  (example: /orders create diamond 64 150)"));
            return;
        }
        Material m = Material.matchMaterial(args[1]);
        if (m == null || m.isAir() || !m.isItem() || plugin.getPrices().baseValue(m) <= 0) {
            p.sendMessage(plugin.msg("I don't know an item called " + args[1] + "."));
            return;
        }
        long amount = plugin.parseAmount(args[2]);
        long price = plugin.parseAmount(args[3]);
        long maxAmount = plugin.getConfig().getLong("orders.max-amount", 100000);
        if (amount < 1 || amount > maxAmount || price < 1) {
            p.sendMessage(plugin.msg("Amount must be 1 to " + maxAmount + " and the price at least $1."));
            return;
        }
        int maxOrders = plugin.getConfig().getInt("orders.max-per-player", 10);
        long owned = orders.values().stream().filter(o -> o.owner.equals(p.getUniqueId())).count();
        if (owned >= maxOrders) {
            p.sendMessage(plugin.msg("You can only have " + maxOrders + " orders at once."));
            return;
        }
        long cost;
        try {
            cost = Math.multiplyExact(amount, price);
        } catch (ArithmeticException ex) {
            p.sendMessage(plugin.msg("That order is too big."));
            return;
        }
        if (!plugin.withdraw(p.getUniqueId(), cost)) {
            p.sendMessage(plugin.msg("You need " + EconomyPlugin.format(cost) + " to place that order."));
            return;
        }
        Order o = new Order(nextId++, p.getUniqueId(), p.getName(), m, price, (int) amount, 0);
        orders.put(o.id, o);
        save();
        p.sendMessage(plugin.msg("Order #" + o.id + " placed: " + amount + "x " + m.name() + " at "
                + EconomyPlugin.format(price) + " each. " + EconomyPlugin.format(cost) + " is held until it's filled or cancelled."));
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

        ItemStack help = new ItemStack(Material.BOOK);
        ItemMeta hm = help.getItemMeta();
        hm.displayName(line("Place an order", NamedTextColor.GOLD));
        hm.lore(List.of(
                line("/orders create <item> <amount> <price each>", NamedTextColor.YELLOW),
                line("Example: /orders create diamond 64 150", NamedTextColor.GRAY),
                line("Your money is held until the order is done.", NamedTextColor.GRAY)));
        help.setItemMeta(hm);
        inv.setItem(49, help);

        if (page < pages - 1) inv.setItem(53, named(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof OrderHolder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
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
        if (e.getInventory().getHolder() instanceof OrderHolder) e.setCancelled(true);
    }

    // ---------- actions ----------

    private int countPlain(Player p, Material m) {
        int have = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s != null && s.getType() == m && !s.hasItemMeta()) have += s.getAmount();
        }
        return have;
    }

    /** Hand over items from your inventory to someone else's order and get paid right away. */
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

    // ---------- helpers ----------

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
