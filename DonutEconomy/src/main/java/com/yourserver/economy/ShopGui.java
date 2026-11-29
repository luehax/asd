package com.yourserver.economy;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ShopGui implements Listener {

    private static final int PAGE_SIZE = 45;
    private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
    private static final Map<String, Long> ENCHANT_PRICES = new HashMap<>();

    private static void ep(long perLevel, String... keys) {
        for (String k : keys) ENCHANT_PRICES.put(k, perLevel);
    }

    static {
        ep(120, "knockback", "punch", "thorns", "bane_of_arthropods", "smite", "piercing", "impaling",
                "fire_protection", "projectile_protection");
        ep(150, "sweeping_edge");
        ep(200, "sharpness", "power", "feather_falling", "blast_protection", "fire_aspect");
        ep(250, "protection", "efficiency", "respiration", "luck_of_the_sea", "lure");
        ep(300, "unbreaking", "aqua_affinity", "depth_strider", "quick_charge", "density", "lunge");
        ep(400, "flame", "soul_speed", "loyalty");
        ep(500, "looting", "multishot", "breach");
        ep(600, "fortune", "riptide", "frost_walker");
        ep(800, "channeling", "wind_burst");
        ep(1500, "silk_touch", "infinity", "swift_sneak");
        ep(3000, "mending");
    }

    private static final class ShopHolder implements InventoryHolder {
        final int page;
        Inventory inv;

        ShopHolder(int page) {
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final class PickerHolder implements InventoryHolder {
        final int target;
        final String query;
        final List<Material> results;
        final int page;
        Inventory inv;

        PickerHolder(int target, String query, List<Material> results, int page) {
            this.target = target;
            this.query = query;
            this.results = results;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final class EnchantHolder implements InventoryHolder {
        final Material material;
        final List<Enchantment> list;
        final Map<Enchantment, Integer> selected = new LinkedHashMap<>();
        long lastClickMs = 0L;
        int lastSlot = -1;
        Inventory inv;

        EnchantHolder(Material material, List<Enchantment> list) {
            this.material = material;
            this.list = list;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final EconomyPlugin plugin;
    private final TreeMap<Integer, Material> slots = new TreeMap<>();
    private final File file;
    private final Map<UUID, Integer> pendingSearch = new ConcurrentHashMap<>();
    private final Map<Material, List<Enchantment>> applicableCache = new HashMap<>();
    private final Random rng = new Random();
    private List<Material> allItems;

    public ShopGui(EconomyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "shop.yml");
        load();
    }

    // ---------- storage ----------

    private void load() {
        if (file.exists()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection sec = yaml.getConfigurationSection("slots");
            if (sec != null) {
                for (String key : sec.getKeys(false)) {
                    try {
                        Material m = Material.matchMaterial(sec.getString(key, ""));
                        if (m != null) slots.put(Integer.parseInt(key), m);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return;
        }
        ConfigurationSection old = plugin.getConfig().getConfigurationSection("shop-prices");
        if (old != null) {
            int i = 0;
            for (String key : old.getKeys(false)) {
                Material m = Material.matchMaterial(key);
                if (m != null && !m.isAir()) slots.put(i++, m);
            }
            save();
        }
    }

    private synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<Integer, Material> e : slots.entrySet()) {
            yaml.set("slots." + e.getKey(), e.getValue().name());
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save shop: " + ex.getMessage());
        }
    }

    // ---------- helpers ----------

    private boolean isAdmin(Player p) {
        return p.hasPermission("donuteconomy.admin");
    }

    private boolean isBedrock(Player p) {
        return p.getUniqueId().getMostSignificantBits() == 0L;
    }

    private void later(Runnable r) {
        Bukkit.getScheduler().runTask(plugin, r);
    }

    private static String pretty(String raw) {
        StringBuilder sb = new StringBuilder();
        for (String part : raw.toLowerCase().split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    private static String roman(int level) {
        return level >= 0 && level < ROMAN.length ? ROMAN[level] : String.valueOf(level);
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

    private void give(Player p, ItemStack item) {
        for (ItemStack extra : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), extra);
        }
    }

    private long enchantPrice(Enchantment en) {
        String key = en.getKey().getKey();
        if (plugin.getConfig().contains("enchant-prices." + key)) {
            return plugin.getConfig().getLong("enchant-prices." + key);
        }
        return ENCHANT_PRICES.getOrDefault(key, 200L);
    }

    private List<Enchantment> applicable(Material m) {
        List<Enchantment> cached = applicableCache.get(m);
        if (cached != null) return cached;
        List<Enchantment> out = new ArrayList<>();
        ItemStack probe = new ItemStack(m);
        for (Enchantment en : Registry.ENCHANTMENT) {
            String key = en.getKey().getKey();
            if (key.endsWith("_curse")) continue;
            if (m == Material.ENCHANTED_BOOK || en.canEnchantItem(probe)) out.add(en);
        }
        out.sort((a, b) -> a.getKey().getKey().compareTo(b.getKey().getKey()));
        if (out.size() > PAGE_SIZE) out = new ArrayList<>(out.subList(0, PAGE_SIZE));
        applicableCache.put(m, out);
        return out;
    }

    // ---------- main shop view ----------

    public void open(Player p, int page) {
        int pagesUsed = slots.isEmpty() ? 1 : slots.lastKey() / PAGE_SIZE + 1;
        int pages = isAdmin(p) ? Math.min(pagesUsed + 1, 40) : pagesUsed;
        page = Math.max(0, Math.min(page, pages - 1));

        ShopHolder holder = new ShopHolder(page);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text("Shop - Page " + (page + 1) + "/" + pages));
        holder.inv = inv;

        boolean admin = isAdmin(p);
        boolean bedrock = isBedrock(p);
        for (int i = 0; i < PAGE_SIZE; i++) {
            Material m = slots.get(page * PAGE_SIZE + i);
            if (m == null) continue;
            ItemStack display = new ItemStack(m);
            ItemMeta meta = display.getItemMeta();
            List<Component> lore = new ArrayList<>();
            long price = plugin.getPrices().buyUnit(m);
            if (!applicable(m).isEmpty()) {
                lore.add(line("From " + EconomyPlugin.format(price), NamedTextColor.GREEN));
                lore.add(line(bedrock ? "Tap to choose enchantments" : "Click to choose enchantments", NamedTextColor.YELLOW));
            } else {
                lore.add(line("Price: " + EconomyPlugin.format(price) + " each", NamedTextColor.GREEN));
                if (bedrock) {
                    lore.add(line("Tap: buy 1 | Shift-tap: buy 64", NamedTextColor.GRAY));
                } else {
                    lore.add(line("Left-click: buy 1", NamedTextColor.GRAY));
                    lore.add(line("Right-click: buy 16", NamedTextColor.GRAY));
                    lore.add(line("Shift-click: buy 64", NamedTextColor.GRAY));
                }
            }
            if (admin) lore.add(line("Admin: shift-right-click to remove", NamedTextColor.RED));
            meta.lore(lore);
            display.setItemMeta(meta);
            inv.setItem(i, display);
        }

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = PAGE_SIZE; s < 54; s++) inv.setItem(s, filler);
        if (page > 0) inv.setItem(45, named(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        if (page < pages - 1) inv.setItem(53, named(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        ItemStack bal = named(Material.GOLD_INGOT,
                "Balance: " + EconomyPlugin.format(plugin.getBalance(p.getUniqueId())), NamedTextColor.GOLD);
        if (admin) {
            ItemMeta bm = bal.getItemMeta();
            bm.lore(List.of(line("Admin: click an empty slot to add an item", NamedTextColor.AQUA)));
            bal.setItemMeta(bm);
        }
        inv.setItem(49, bal);
        p.openInventory(inv);
    }

    private void clickShop(InventoryClickEvent e, Player p, ShopHolder h) {
        if (e.getClickedInventory() != e.getInventory()) return;
        int raw = e.getRawSlot();
        if (raw == 45 && h.page > 0) {
            later(() -> open(p, h.page - 1));
            return;
        }
        if (raw == 53) {
            later(() -> open(p, h.page + 1));
            return;
        }
        if (raw < 0 || raw >= PAGE_SIZE) return;

        int index = h.page * PAGE_SIZE + raw;
        Material m = slots.get(index);
        if (m == null) {
            if (isAdmin(p)) later(() -> openPicker(p, index));
            return;
        }
        ClickType click = e.getClick();
        if (click == ClickType.SHIFT_RIGHT && isAdmin(p)) {
            slots.remove(index);
            save();
            p.sendMessage(plugin.msg("Removed " + pretty(m.name()) + " from the shop."));
            later(() -> open(p, h.page));
            return;
        }
        if (!applicable(m).isEmpty()) {
            later(() -> openEnchant(p, m));
            return;
        }

        int amount;
        if (isBedrock(p)) {
            amount = (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) ? 64 : 1;
        } else {
            amount = (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) ? 64
                    : click == ClickType.RIGHT ? 16 : click == ClickType.LEFT ? 1 : 0;
        }
        if (amount == 0) return;

        long cost = plugin.getPrices().buyUnit(m) * amount;
        if (!plugin.withdraw(p.getUniqueId(), cost)) {
            p.sendMessage(plugin.msg("You need " + EconomyPlugin.format(cost) + " to buy that."));
            return;
        }
        give(p, new ItemStack(m, amount));
        p.sendMessage(plugin.msg("Bought " + amount + "x " + pretty(m.name()) + " for " + EconomyPlugin.format(cost) + "."));
        later(() -> open(p, h.page));
    }

    // ---------- admin item picker ----------

    private List<Material> allItems() {
        if (allItems == null) {
            List<Material> out = new ArrayList<>();
            for (Material m : Material.values()) {
                if (m.name().startsWith("LEGACY_") || m.isAir() || !m.isItem()) continue;
                if (plugin.getPrices().baseValue(m) <= 0) continue;
                out.add(m);
            }
            out.sort((a, b) -> a.name().compareTo(b.name()));
            allItems = out;
        }
        return allItems;
    }

    public void openPicker(Player p, int target) {
        List<Material> list = new ArrayList<>(allItems());
        Collections.shuffle(list, rng);
        renderPicker(p, new PickerHolder(target, "", list, 0));
    }

    private void openSearch(Player p, int target, String query) {
        final String q = query.toLowerCase().trim().replace(' ', '_');
        List<Material> list = new ArrayList<>();
        for (Material m : allItems()) {
            if (m.name().toLowerCase().contains(q)) list.add(m);
        }
        list.sort((a, b) -> {
            boolean as = a.name().toLowerCase().startsWith(q);
            boolean bs = b.name().toLowerCase().startsWith(q);
            if (as != bs) return as ? -1 : 1;
            return a.name().compareTo(b.name());
        });
        renderPicker(p, new PickerHolder(target, q, list, 0));
    }

    private void renderPicker(Player p, PickerHolder old) {
        int pages = Math.max(1, (int) Math.ceil(old.results.size() / (double) PAGE_SIZE));
        int page = Math.max(0, Math.min(old.page, pages - 1));
        PickerHolder h = new PickerHolder(old.target, old.query, old.results, page);
        String title = old.query.isEmpty() ? "Add item - random picks" : "Add item - search: " + old.query;
        Inventory inv = Bukkit.createInventory(h, 54, Component.text(title));
        h.inv = inv;

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < h.results.size(); i++) {
            Material m = h.results.get(start + i);
            ItemStack display = new ItemStack(m);
            ItemMeta meta = display.getItemMeta();
            List<Component> lore = new ArrayList<>();
            lore.add(line("Shop price: " + EconomyPlugin.format(plugin.getPrices().buyUnit(m)), NamedTextColor.GREEN));
            lore.add(line("Click to add to the shop", NamedTextColor.YELLOW));
            meta.lore(lore);
            display.setItemMeta(meta);
            inv.setItem(i, display);
        }
        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = PAGE_SIZE; s < 54; s++) inv.setItem(s, filler);
        if (page > 0) inv.setItem(45, named(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        inv.setItem(47, named(Material.BARRIER, "Cancel", NamedTextColor.RED));
        inv.setItem(49, named(Material.COMPASS, "Search (type in chat)", NamedTextColor.AQUA));
        if (old.query.isEmpty()) inv.setItem(51, named(Material.ENDER_EYE, "Shuffle picks", NamedTextColor.LIGHT_PURPLE));
        if (page < pages - 1) inv.setItem(53, named(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        p.openInventory(inv);
    }

    private void clickPicker(InventoryClickEvent e, Player p, PickerHolder h) {
        if (!isAdmin(p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        int raw = e.getRawSlot();
        if (raw == 45 && h.page > 0) {
            later(() -> renderPicker(p, new PickerHolder(h.target, h.query, h.results, h.page - 1)));
            return;
        }
        if (raw == 53) {
            later(() -> renderPicker(p, new PickerHolder(h.target, h.query, h.results, h.page + 1)));
            return;
        }
        if (raw == 47) {
            later(() -> open(p, h.target / PAGE_SIZE));
            return;
        }
        if (raw == 49) {
            pendingSearch.put(p.getUniqueId(), h.target);
            p.sendMessage(plugin.msg("Type what to search for in chat (like elytra or sword), or type cancel."));
            later(() -> p.closeInventory());
            return;
        }
        if (raw == 51 && h.query.isEmpty()) {
            later(() -> openPicker(p, h.target));
            return;
        }
        if (raw < 0 || raw >= PAGE_SIZE) return;
        int idx = h.page * PAGE_SIZE + raw;
        if (idx >= h.results.size()) return;
        Material m = h.results.get(idx);
        slots.put(h.target, m);
        save();
        p.sendMessage(plugin.msg("Added " + pretty(m.name()) + " to the shop."));
        later(() -> open(p, h.target / PAGE_SIZE));
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        Integer target = pendingSearch.remove(p.getUniqueId());
        if (target == null) return;
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        later(() -> {
            if (text.equalsIgnoreCase("cancel") || text.isEmpty()) {
                open(p, target / PAGE_SIZE);
            } else {
                openSearch(p, target, text);
            }
        });
    }

    // ---------- enchantment chooser ----------

    private void openEnchant(Player p, Material m) {
        EnchantHolder h = new EnchantHolder(m, applicable(m));
        Inventory inv = Bukkit.createInventory(h, 54, Component.text("Enchant - " + pretty(m.name())));
        h.inv = inv;
        fillEnchant(p, h);
        p.openInventory(inv);
    }

    private long enchantTotal(EnchantHolder h) {
        long sum = 0;
        for (Map.Entry<Enchantment, Integer> e : h.selected.entrySet()) sum += enchantPrice(e.getKey()) * e.getValue();
        return sum;
    }

    private ItemStack buildItem(EnchantHolder h) {
        ItemStack item = new ItemStack(h.material);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof EnchantmentStorageMeta es) {
            for (Map.Entry<Enchantment, Integer> e : h.selected.entrySet()) es.addStoredEnchant(e.getKey(), e.getValue(), true);
        } else if (meta != null) {
            for (Map.Entry<Enchantment, Integer> e : h.selected.entrySet()) meta.addEnchant(e.getKey(), e.getValue(), true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private void fillEnchant(Player p, EnchantHolder h) {
        Inventory inv = h.inv;
        inv.clear();
        boolean bedrock = isBedrock(p);
        for (int i = 0; i < h.list.size() && i < PAGE_SIZE; i++) {
            Enchantment en = h.list.get(i);
            int level = h.selected.getOrDefault(en, 0);
            ItemStack icon = new ItemStack(level > 0 ? Material.ENCHANTED_BOOK : Material.BOOK, Math.max(1, level));
            ItemMeta meta = icon.getItemMeta();
            String name = pretty(en.getKey().getKey()) + (level > 0 ? " " + roman(level) : "");
            meta.displayName(line(name, level > 0 ? NamedTextColor.GREEN : NamedTextColor.WHITE));
            List<Component> lore = new ArrayList<>();
            lore.add(line("Max level: " + roman(en.getMaxLevel()), NamedTextColor.GRAY));
            lore.add(line("Price: " + EconomyPlugin.format(enchantPrice(en)) + " per level", NamedTextColor.GREEN));
            if (bedrock) {
                lore.add(line("Tap: cycle level (0 -> " + roman(en.getMaxLevel()) + ")", NamedTextColor.YELLOW));
            } else {
                lore.add(line("Left-click: level up", NamedTextColor.YELLOW));
                lore.add(line("Right-click: level down", NamedTextColor.YELLOW));
            }
            meta.lore(lore);
            icon.setItemMeta(meta);
            inv.setItem(i, icon);
        }

        long itemPrice = plugin.getPrices().buyUnit(h.material);
        long enchPrice = enchantTotal(h);
        long total = itemPrice + enchPrice;

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = PAGE_SIZE; s < 54; s++) inv.setItem(s, filler);
        inv.setItem(45, named(Material.ARROW, "Back to shop", NamedTextColor.YELLOW));
        inv.setItem(46, buildItem(h));

        ItemStack buy = new ItemStack(Material.EMERALD_BLOCK);
        ItemMeta bm = buy.getItemMeta();
        bm.displayName(Component.text("Buy for " + EconomyPlugin.format(total), NamedTextColor.GREEN, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(line("Item: " + EconomyPlugin.format(itemPrice), NamedTextColor.GRAY));
        lore.add(line("Enchantments: " + EconomyPlugin.format(enchPrice), NamedTextColor.GRAY));
        lore.add(line("Your balance: " + EconomyPlugin.format(plugin.getBalance(p.getUniqueId())), NamedTextColor.GOLD));
        bm.lore(lore);
        buy.setItemMeta(bm);
        inv.setItem(49, buy);

        inv.setItem(53, named(Material.BARRIER, "Clear enchantments", NamedTextColor.RED));
    }

    private void clickEnchant(InventoryClickEvent e, Player p, EnchantHolder h) {
        if (e.getClickedInventory() != e.getInventory()) return;
        int raw = e.getRawSlot();
        if (raw == 45) {
            later(() -> open(p, 0));
            return;
        }
        if (raw == 53) {
            h.selected.clear();
            fillEnchant(p, h);
            return;
        }
        if (raw == 49) {
            long total = plugin.getPrices().buyUnit(h.material) + enchantTotal(h);
            if (!plugin.withdraw(p.getUniqueId(), total)) {
                p.sendMessage(plugin.msg("You need " + EconomyPlugin.format(total) + " to buy that."));
                return;
            }
            give(p, buildItem(h));
            p.sendMessage(plugin.msg("Bought " + pretty(h.material.name()) + " for " + EconomyPlugin.format(total) + "."));
            fillEnchant(p, h);
            return;
        }
        if (raw < 0 || raw >= h.list.size() || raw >= PAGE_SIZE) return;

        Enchantment en = h.list.get(raw);
        int level = h.selected.getOrDefault(en, 0);

        if (isBedrock(p)) {
            long now = System.currentTimeMillis();
            if (raw == h.lastSlot && (now - h.lastClickMs) < 120L) {
                return; // Ignore duplicate Geyser packet on the same tap
            }
            h.lastSlot = raw;
            h.lastClickMs = now;
            level = (level >= en.getMaxLevel()) ? 0 : level + 1;
        } else {
            ClickType click = e.getClick();
            if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                level--;
            } else if (click == ClickType.LEFT || click == ClickType.SHIFT_LEFT) {
                level++;
            } else {
                return;
            }
            if (level > en.getMaxLevel()) level = en.getMaxLevel();
        }

        if (level <= 0) {
            h.selected.remove(en);
        } else {
            for (Enchantment other : new ArrayList<>(h.selected.keySet())) {
                if (!other.equals(en) && other.conflictsWith(en)) h.selected.remove(other);
            }
            h.selected.put(en, level);
        }
        fillEnchant(p, h);
    }

    // ---------- events ----------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (holder instanceof ShopHolder h) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p) clickShop(e, p, h);
        } else if (holder instanceof PickerHolder h) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p) clickPicker(e, p, h);
        } else if (holder instanceof EnchantHolder h) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p) clickEnchant(e, p, h);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (holder instanceof ShopHolder || holder instanceof PickerHolder || holder instanceof EnchantHolder) {
            e.setCancelled(true);
        }
    }
}
