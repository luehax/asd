package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SidebarManager implements Listener {

    private static final int LINES = 5;

    private final EconomyPlugin plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Set<UUID> disabled = new HashSet<>();

    public SidebarManager(EconomyPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) update(p);
        }, 20L, 20L);
    }

    public void toggle(Player p) {
        if (disabled.remove(p.getUniqueId())) {
            update(p);
            p.sendMessage(plugin.msg("Sidebar enabled."));
        } else {
            disabled.add(p.getUniqueId());
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            p.sendMessage(plugin.msg("Sidebar hidden. Use /sidebar again to show it."));
        }
    }

    private Scoreboard create() {
        Scoreboard b = Bukkit.getScoreboardManager().getNewScoreboard();
        String title = plugin.getConfig().getString("server-name", "MY SMP");
        Objective o = b.registerNewObjective("eco", Criteria.DUMMY,
                Component.text(title, NamedTextColor.GOLD, TextDecoration.BOLD));
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        for (int i = 0; i < LINES; i++) {
            String entry = "\u00a7" + i;
            Team t = b.registerNewTeam("l" + i);
            t.addEntry(entry);
            o.getScore(entry).setScore(LINES - i);
        }
        return b;
    }

    private void set(Scoreboard b, int line, Component text) {
        Team t = b.getTeam("l" + line);
        if (t != null) t.prefix(text);
    }

    public void update(Player p) {
        if (disabled.contains(p.getUniqueId())) return;
        Scoreboard b = boards.computeIfAbsent(p.getUniqueId(), id -> create());
        if (p.getScoreboard() != b) p.setScoreboard(b);

        set(b, 0, Component.empty());
        set(b, 1, Component.text("Balance: ", NamedTextColor.GRAY)
                .append(Component.text(EconomyPlugin.format(plugin.getBalance(p.getUniqueId())), NamedTextColor.GREEN)));
        set(b, 2, Component.text("Online: ", NamedTextColor.GRAY)
                .append(Component.text(String.valueOf(Bukkit.getOnlinePlayers().size()), NamedTextColor.WHITE)));
        set(b, 3, Component.empty());
        set(b, 4, Component.text(plugin.getConfig().getString("sidebar-footer", "play.yourserver.net"),
                NamedTextColor.YELLOW));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        boards.remove(e.getPlayer().getUniqueId());
        disabled.remove(e.getPlayer().getUniqueId());
    }
}
