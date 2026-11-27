package com.yourserver.economy;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sidebar (IGN, ping, money, playtime) and the balance shown above every player's head.
 * The head display uses a scoreboard team suffix, so it shows next to the name tag and in the tab list too.
 */
public class SidebarManager implements Listener {

    private static final int LINES = 7;

    private final EconomyPlugin plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Set<UUID> hidden = new HashSet<>();
    private final Map<UUID, Long> totals = new ConcurrentHashMap<>(); // seconds from finished sessions
    private final Map<UUID, Long> joined = new ConcurrentHashMap<>(); // join time in millis
    private final File file;

    public SidebarManager(EconomyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "playtime.yml");
        if (file.exists()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            for (String key : yaml.getKeys(false)) {
                try {
                    totals.put(UUID.fromString(key), yaml.getLong(key));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    // ---------- lifecycle ----------

    public void start() {
        for (Player p : Bukkit.getOnlinePlayers()) joined.putIfAbsent(p.getUniqueId(), System.currentTimeMillis());
        Bukkit.getScheduler().runTaskTimer(plugin, this::updateAll, 20L, 20L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::saveData, 6000L, 6000L);
    }

    public void shutdown() {
        for (UUID id : new HashSet<>(joined.keySet())) endSession(id);
        saveData();
    }

    private void endSession(UUID id) {
        Long start = joined.remove(id);
        if (start != null) totals.merge(id, (System.currentTimeMillis() - start) / 1000, Long::sum);
    }

    public synchronized void saveData() {
        Map<UUID, Long> snapshot = new HashMap<>(totals);
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Long> e : joined.entrySet()) {
            snapshot.merge(e.getKey(), (now - e.getValue()) / 1000, Long::sum);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Long> e : snapshot.entrySet()) yaml.set(e.getKey().toString(), e.getValue());
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save playtime: " + ex.getMessage());
        }
    }

    // ---------- commands ----------

    public void toggle(Player p) {
        if (hidden.remove(p.getUniqueId())) {
            p.sendMessage(plugin.msg("Sidebar shown."));
        } else {
            hidden.add(p.getUniqueId());
            p.sendMessage(plugin.msg("Sidebar hidden. Use /sidebar again to show it."));
        }
        updateAll();
    }

    // ---------- playtime ----------

    private String playtime(UUID id) {
        long secs = totals.getOrDefault(id, 0L);
        Long j = joined.get(id);
        if (j != null) secs += (System.currentTimeMillis() - j) / 1000;
        long d = secs / 86400;
        long h = (secs % 86400) / 3600;
        long m = (secs % 3600) / 60;
        if (d == 0 && h == 0) return m + "m";
        return d + "d " + h + "h";
    }

    // ---------- scoreboard ----------

    private Scoreboard create() {
        Scoreboard b = Bukkit.getScoreboardManager().getNewScoreboard();
        String title = plugin.getConfig().getString("server-name", "STRUDSMP");
        Objective o = b.registerNewObjective("eco", Criteria.DUMMY,
                Component.text(title, NamedTextColor.GOLD, TextDecoration.BOLD));
        o.numberFormat(NumberFormat.blank());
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

    private static String teamName(UUID id) {
        return "m" + id.toString().replace("-", "").substring(0, 15);
    }

    private void updateAll() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Scoreboard b = boards.computeIfAbsent(viewer.getUniqueId(), id -> create());
            if (viewer.getScoreboard() != b) viewer.setScoreboard(b);

            if (hidden.contains(viewer.getUniqueId())) {
                b.clearSlot(DisplaySlot.SIDEBAR);
            } else {
                Objective o = b.getObjective("eco");
                if (o != null) o.setDisplaySlot(DisplaySlot.SIDEBAR);
                drawSidebar(viewer, b);
            }
            for (Player target : Bukkit.getOnlinePlayers()) nameTag(b, target);
        }
    }

    private void drawSidebar(Player p, Scoreboard b) {
        int ping = p.getPing();
        NamedTextColor pingColor = ping < 60 ? NamedTextColor.GREEN : ping < 120 ? NamedTextColor.YELLOW : NamedTextColor.RED;

        set(b, 0, Component.empty());
        set(b, 1, Component.text("IGN: ", NamedTextColor.GRAY).append(Component.text(p.getName(), NamedTextColor.WHITE)));
        set(b, 2, Component.text("Ping: ", NamedTextColor.GRAY).append(Component.text(ping + "ms", pingColor)));
        set(b, 3, Component.text("Money: ", NamedTextColor.GRAY)
                .append(Component.text(EconomyPlugin.format(plugin.getBalance(p.getUniqueId())), NamedTextColor.GREEN)));
        set(b, 4, Component.text("Playtime: ", NamedTextColor.GRAY)
                .append(Component.text(playtime(p.getUniqueId()), NamedTextColor.WHITE)));
        set(b, 5, Component.empty());
        set(b, 6, Component.text(plugin.getConfig().getString("sidebar-footer", "play.yourserver.net"),
                NamedTextColor.YELLOW));
    }

    /** Puts the target's balance next to their name tag on this viewer's scoreboard. */
    private void nameTag(Scoreboard b, Player target) {
        String name = teamName(target.getUniqueId());
        Team t = b.getTeam(name);
        if (t == null) {
            t = b.registerNewTeam(name);
            t.addEntry(target.getName());
        }
        t.suffix(Component.text(" " + EconomyPlugin.format(plugin.getBalance(target.getUniqueId())),
                NamedTextColor.GREEN));
    }

    // ---------- events ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        joined.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        endSession(id);
        boards.remove(id);
        hidden.remove(id);
        String name = teamName(id);
        for (Scoreboard b : boards.values()) {
            Team t = b.getTeam(name);
            if (t != null) t.unregister();
        }
    }
}
