package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SellMenu implements Listener {

    private static final int TOP = 45;
    private static final int INFO = 45;
    private static final int CONFIRM = 49;
    private static final int CANCEL = 53;

    private static final class SellHolder implements InventoryHolder {
        Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final EconomyPlugin plugin;

    public SellMenu(EconomyPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------- open ----------

    public void open(Player p) {
        SellHolder holder = new SellHolder();
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text("Sell Items - drop items in"));
        holder.inv = inv;

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY);
        for (int s = TOP; s < 54; s++) inv.setItem(s, filler);
        inv.setItem(CANCEL, named(Material.RED_STAINED_GLASS_PANE, "Cancel (items are returned)", NamedTextColor.RED));
        refresh(inv);
        p.openInventory(inv);
    }

    // ---------- live total ----------

    private void add(Map<Material, double[]> agg, Material m, int amount, double value) {
        double[] a = agg.computeIfAbsent(m, k -> new double[2]);
        a[0] += amount;
        a[1] += value;
    }

    private void refresh(Inventory inv) {
        PriceManager pm = plugin.getPrices();
        double total = 0;
        int stuck = 0;
        Map<Material, double[]> agg = new LinkedHashMap<>();

        for (int i = 0; i < TOP; i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;

            ItemStack[] inside = pm.containerContents(it);
            if (inside != null) {
                // shulker box: its contents are sold, the box comes back to the player
                for (ItemStack in : inside) {
                    if (in == null || in.getType().isAir()) continue;
                    double v = pm.sellValue(in);
                    if (v > 0) {
                        total += v;
                        add(agg, in.getType(), in.getAmount(), v);
                    }
                }
                continue;
            }
            double v = pm.sellValue(it);
            if (v > 0) {
                total += v;
                add(agg, it.getType(), it.getAmount(), v);
            } else {
                stuck++;
            }
        }

        long payout = (long) Math.floor(total);

        List<Component> infoLore = new ArrayList<>();
        infoLore.add(grayLine("Prices follow each item's value and the"));
        infoLore.add(grayLine("Auction House market. Damaged items pay less."));
        infoLore.add(grayLine("Shulker boxes: the items inside are sold"));
        infoLore.add(grayLine("and the box comes back to you."));
        infoLore.add(Component.empty());
        int shown = 0;
        for (Map.Entry<Material, double[]> e : agg.entrySet()) {
            if (shown++ >= 8) {
                infoLore.add(grayLine("...and more"));
                break;
            }
            infoLore.add(Component.text((long) e.getValue()[0] + "x " + e.getKey().name() + " - "
                            + EconomyPlugin.format((long) Math.floor(e.getValue()[1])), NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
        }
        ItemStack info = new ItemStack(Material.BOOK);
        ItemMeta im = info.getItemMeta();
        im.displayName(Component.text("How prices work", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        im.lore(infoLore);
        info.setItemMeta(im);
        inv.setItem(INFO, info);

        boolean ok = payout >= 1;
        ItemStack btn = new ItemStack(ok ? Material.EMERALD_BLOCK : Material.GRAY_CONCRETE);
        ItemMeta bm = btn.getItemMeta();
        bm.displayName(Component.text(ok ? "Sell for " + EconomyPlugin.format(payout) : "Nothing to sell yet",
                ok ? NamedTextColor.GREEN : NamedTextColor.GRAY, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        if (ok) lore.add(grayLine("Click to sell everything in the menu"));
        else lore.add(grayLine("Put items in the top slots"));
        if (stuck > 0) {
            lore.add(Component.text(stuck + " slot(s) can't be sold (returned to you)", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false));
        }
        bm.lore(lore);
        btn.setItemMeta(bm);
        inv.setItem(CONFIRM, btn);
    }

    // ---------- events ----------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof SellHolder h)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        int raw = e.getRawSlot();
        if (raw >= TOP && raw < 54) {
            e.setCancelled(true);
            if (raw == CONFIRM) {
                confirm(p, h);
            } else if (raw == CANCEL) {
                Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
            }
            return;
        }
        if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            e.setCancelled(true);
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> refresh(h.inv));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getInventory().getHolder() instanceof SellHolder h)) return;
        for (int slot : e.getRawSlots()) {
            if (slot >= TOP && slot < 54) {
                e.setCancelled(true);
                return;
            }
        }
        Bukkit.getScheduler().runTask(plugin, () -> refresh(h.inv));
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof SellHolder h)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        for (int i = 0; i < TOP; i++) {
            ItemStack it = h.inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;
            h.inv.setItem(i, null);
            for (ItemStack extra : p.getInventory().addItem(it).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), extra);
            }
        }
    }

    // ---------- selling ----------

    private double slotValue(PriceManager pm, ItemStack it) {
        if (pm.containerContents(it) != null) return pm.containerValue(it);
        return pm.sellValue(it);
    }

    private void confirm(Player p, SellHolder h) {
        PriceManager pm = plugin.getPrices();
        double total = 0;
        for (int i = 0; i < TOP; i++) {
            ItemStack it = h.inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;
            total += slotValue(pm, it);
        }
        long payout = (long) Math.floor(total);
        if (payout < 1) {
            p.sendMessage(plugin.msg("There's nothing worth selling in the menu."));
            return;
        }
        for (int i = 0; i < TOP; i++) {
            ItemStack it = h.inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;
            if (pm.containerContents(it) != null) {
                // empty the sellable items out of the box; the box stays in the menu and is returned on close
                pm.emptySellable(it);
                h.inv.setItem(i, it);
            } else if (pm.sellValue(it) > 0) {
                h.inv.setItem(i, null);
            }
        }
        plugin.deposit(p.getUniqueId(), payout);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        p.sendMessage(plugin.msg("Sold for " + ChatColor.GREEN + EconomyPlugin.format(payout)
                + ChatColor.YELLOW + ". New balance: " + ChatColor.GREEN
                + EconomyPlugin.format(plugin.getBalance(p.getUniqueId()))));
        refresh(h.inv);
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
    }

    /** /sell hand */
    public void quickSell(Player p) {
        PriceManager pm = plugin.getPrices();
        ItemStack hand = p.getInventory().getItemInMainHand().clone();
        if (hand.getType().isAir()) {
            p.sendMessage(plugin.msg("Hold the item you want to sell."));
            return;
        }
        if (pm.containerContents(hand) != null) {
            long payout = (long) Math.floor(pm.containerValue(hand));
            if (payout < 1) {
                p.sendMessage(plugin.msg("Nothing sellable inside that."));
                return;
            }
            pm.emptySellable(hand);
            p.getInventory().setItemInMainHand(hand);
            plugin.deposit(p.getUniqueId(), payout);
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            p.sendMessage(plugin.msg("Sold the contents for " + ChatColor.GREEN + EconomyPlugin.format(payout)
                    + ChatColor.YELLOW + ". The box stays with you."));
            return;
        }
        long payout = (long) Math.floor(pm.sellValue(hand));
        if (payout < 1) {
            p.sendMessage(plugin.msg("That item can't be sold."));
            return;
        }
        p.getInventory().setItemInMainHand(null);
        plugin.deposit(p.getUniqueId(), payout);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        p.sendMessage(plugin.msg("Sold " + hand.getAmount() + "x " + hand.getType().name() + " for "
                + ChatColor.GREEN + EconomyPlugin.format(payout)));
    }

    // ---------- helpers ----------

    private Component grayLine(String text) {
        return Component.text(text, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack named(Material m, String name, NamedTextColor color) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }
}
