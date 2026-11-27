package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ShopGui implements Listener {

    private static final int PAGE_SIZE = 45;

    private static final class ShopHolder implements InventoryHolder {
        final int page;
        final Map<Integer, Material> slotToMaterial = new HashMap<>();
        Inventory inv;

        ShopHolder(int page) {
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final EconomyPlugin plugin;

    public ShopGui(EconomyPlugin plugin) {
        this.plugin = plugin;
    }

    private List<Material> shopItems() {
        List<Material> out = new ArrayList<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("shop-prices");
        if (sec == null) return out;
        for (String key : sec.getKeys(false)) {
            Material m = Material.matchMaterial(key);
            if (m != null && m != Material.AIR && sec.getLong(key) > 0) out.add(m);
        }
        return out;
    }

    private long priceOf(Material m) {
        return plugin.getConfig().getLong("shop-prices." + m.name(), 0);
    }

    public void open(Player p, int page) {
        List<Material> items = shopItems();
        int pages = Math.max(1, (int) Math.ceil(items.size() / (double) PAGE_SIZE));
        page = Math.max(0, Math.min(page, pages - 1));

        ShopHolder holder = new ShopHolder(page);
        Inventory inv = Bukkit.createInventory(holder, 54,
                Component.text("Shop - Page " + (page + 1) + "/" + pages));
        holder.inv = inv;

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < items.size(); i++) {
            Material m = items.get(start + i);
            ItemStack display = new ItemStack(m);
            ItemMeta meta = display.getItemMeta();
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Price: " + EconomyPlugin.format(priceOf(m)) + " each", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Left-click: buy 1", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Right-click: buy 16", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Shift-click: buy 64", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            display.setItemMeta(meta);
            inv.setItem(i, display);
            holder.slotToMaterial.put(i, m);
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
        if (!(e.getInventory().getHolder() instanceof ShopHolder h)) return;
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
        Material m = h.slotToMaterial.get(slot);
        if (m == null) return;

        ClickType click = e.getClick();
        int amount;
        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) amount = 64;
        else if (click == ClickType.RIGHT) amount = 16;
        else if (click == ClickType.LEFT) amount = 1;
        else return;

        long cost = priceOf(m) * amount;
        if (!plugin.withdraw(p.getUniqueId(), cost)) {
            p.sendMessage(plugin.msg("You need " + EconomyPlugin.format(cost) + " to buy that."));
            return;
        }
        Map<Integer, ItemStack> leftover = p.getInventory().addItem(new ItemStack(m, amount));
        for (ItemStack extra : leftover.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), extra);
        }
        p.sendMessage(plugin.msg("Bought " + amount + "x " + m.name() + " for " + EconomyPlugin.format(cost) + "."));
        Bukkit.getScheduler().runTask(plugin, () -> open(p, h.page));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof ShopHolder) e.setCancelled(true);
    }

    private ItemStack named(Material m, String name, NamedTextColor color) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }
}
