package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.ItemStack;

/** Shows what the item in your hand sells for (action bar, above the hotbar) whenever you switch slots. */
public class PriceHud implements Listener {

    private final EconomyPlugin plugin;

    public PriceHud(EconomyPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        // the new slot only becomes active after this event, so look one tick later
        Bukkit.getScheduler().runTask(plugin, () -> show(p));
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

    public void show(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) return;
        PriceManager pm = plugin.getPrices();
        String name = pretty(hand.getType().name());

        if (pm.containerContents(hand) != null) {
            long v = (long) Math.floor(pm.containerValue(hand));
            p.sendActionBar(Component.text(name + " - contents sell for ", NamedTextColor.YELLOW)
                    .append(Component.text(EconomyPlugin.format(v), NamedTextColor.GREEN)));
            return;
        }
        double unit = pm.sellUnit(hand);
        if (unit <= 0) return;
        long stack = (long) Math.floor(unit * hand.getAmount());
        Component msg = Component.text(name + " - ", NamedTextColor.YELLOW)
                .append(Component.text(EconomyPlugin.formatDecimal(unit) + " each", NamedTextColor.GREEN));
        if (hand.getAmount() > 1) {
            msg = msg.append(Component.text("  |  stack ", NamedTextColor.GRAY))
                    .append(Component.text(EconomyPlugin.format(stack), NamedTextColor.GREEN));
        }
        p.sendActionBar(msg);
    }
}
