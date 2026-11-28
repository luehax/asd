package com.yourserver.economy;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class SidebarManager implements Listener {

    private static final int MAX_LINES = 10;

    private final EconomyPlugin plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Set<UUID> hidden = new HashSet<>();
    private final Map<UUID, Long> totals = new ConcurrentHashMap<>();
    private final Map<UUID, Long> joined = new ConcurrentHashMap<>();
    private final File file;

    private YamlConfiguration cachedCoreData = new YamlConfiguration();
    private long lastCoreReadMs = 0L;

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

    public void toggle(Player p) {
        if (hidden.remove(p.getUniqueId())) {
            p.sendMessage(plugin.msg("Sidebar shown."));
        } else {
            hidden.add(p.getUniqueId());
            p.sendMessage(plugin.msg("Sidebar hidden. Use /sidebar again to show it."));
        }
        updateAll();
    }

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

    private void refreshCoreDataIfNeeded() {
        long now = System.currentTimeMillis();
        if (now - lastCoreReadMs < 1000L) return;
        lastCoreReadMs = now;

        Plugin core = Bukkit.getPluginManager().getPlugin("StrudSMPCore");
        if (core != null) {
            File coreFile = new File(core.getDataFolder(), "playerdata.yml");
            if (coreFile.exists()) {
                cachedCoreData = YamlConfiguration.loadConfiguration(coreFile);
            }
        }
    }

    private boolean isSettingOn(UUID uuid, String key, boolean def) {
        return cachedCoreData.getBoolean(uuid.toString() + ".booleans." + key, def);
    }

    private int getCoreInt(UUID uuid, String key) {
        return cachedCoreData.getInt(uuid.toString() + "." + key, 0);
    }

    private String getRankName(UUID uuid) {
        Plugin ranks = Bukkit.getPluginManager().getPlugin("StrudsRanks");
        if (ranks != null && ranks.isEnabled()) {
            try {
                Method m = ranks.getClass().getMethod("getRankName", UUID.class);
                Object res = m.invoke(ranks, uuid);
                if (res instanceof String s) return s;
            } catch (Exception ignored) {}
        }
        return "DEFAULT";
    }

    private Scoreboard create() {
        Scoreboard b = Bukkit.getScoreboardManager().getNewScoreboard();
        String title = plugin.getConfig().getString("server-name", "STRUD SMP");
        Objective o = b.registerNewObjective("eco", Criteria.DUMMY,
                Component.text(title, NamedTextColor.GOLD, TextDecoration.BOLD));
        o.numberFormat(NumberFormat.blank());
        o.setDisplaySlot(DisplaySlot.SIDEBAR);

        // Separate line above the player's name for their money balance
        Objective below = b.registerNewObjective("bal_tag", Criteria.DUMMY, Component.empty());
        below.setDisplaySlot(DisplaySlot.BELOW_NAME);

        for (int i = 0; i < MAX_LINES; i++) {
            String entry = "\u00a7" + i;
            Team t = b.registerNewTeam("l" + i);
            t.addEntry(entry);
        }
        return b;
    }

    private static String teamName(UUID id) {
        return "m" + id.toString().replace("-", "").substring(0, 15);
    }

    private void updateAll() {
        refreshCoreDataIfNeeded();

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            UUID id = viewer.getUniqueId();
            Scoreboard b = boards.computeIfAbsent(id, k -> create());
            if (viewer.getScoreboard() != b) viewer.setScoreboard(b);

            boolean sbEnabled = isSettingOn(id, "sb_enabled", true);
            if (hidden.contains(id) || !sbEnabled) {
                b.clearSlot(DisplaySlot.SIDEBAR);
            } else {
                Objective o = b.getObjective("eco");
                if (o != null) {
                    o.setDisplaySlot(DisplaySlot.SIDEBAR);
                    drawSidebar(viewer, b, o);
                }
            }
            for (Player target : Bukkit.getOnlinePlayers()) nameTag(b, target);
        }
    }

    private void drawSidebar(Player p, Scoreboard b, Objective o) {
        UUID id = p.getUniqueId();
        int ping = p.getPing();
        NamedTextColor pingColor = ping < 60 ? NamedTextColor.GREEN : ping < 120 ? NamedTextColor.YELLOW : NamedTextColor.RED;

        List<Component> lines = new ArrayList<>();
        lines.add(Component.empty());
        lines.add(Component.text("IGN: ", NamedTextColor.GRAY).append(Component.text(p.getName(), NamedTextColor.WHITE)));
        lines.add(Component.text("Ping: ", NamedTextColor.GRAY).append(Component.text(ping + "ms", pingColor)));

        if (isSettingOn(id, "sb_money", true)) {
            lines.add(Component.text("Money: ", NamedTextColor.GRAY)
                    .append(Component.text(EconomyPlugin.format(plugin.getBalance(id)), NamedTextColor.GREEN)));
        }

        if (isSettingOn(id, "sb_sins", true)) {
            int sins = getCoreInt(id, "sins");
            lines.add(Component.text("Sins: ", NamedTextColor.GRAY)
                    .append(Component.text(String.valueOf(sins), NamedTextColor.LIGHT_PURPLE)));
        }

        if (isSettingOn(id, "sb_kills", true)) {
            int kills = Math.max(getCoreInt(id, "kills"), p.getStatistic(Statistic.PLAYER_KILLS));
            lines.add(Component.text("Kills: ", NamedTextColor.GRAY)
                    .append(Component.text(String.valueOf(kills), NamedTextColor.RED)));
        }

        if (isSettingOn(id, "sb_deaths", true)) {
            int deaths = Math.max(getCoreInt(id, "deaths"), p.getStatistic(Statistic.DEATHS));
            lines.add(Component.text("Deaths: ", NamedTextColor.GRAY)
                    .append(Component.text(String.valueOf(deaths), NamedTextColor.DARK_RED)));
        }

        if (isSettingOn(id, "sb_playtime", true)) {
            lines.add(Component.text("Playtime: ", NamedTextColor.GRAY)
                    .append(Component.text(playtime(id), NamedTextColor.WHITE)));
        }

        lines.add(Component.empty());
        lines.add(Component.text(plugin.getConfig().getString("sidebar-footer", "play.strudsmp.net"),
                NamedTextColor.YELLOW));

        int total = Math.min(lines.size(), MAX_LINES);
        for (int i = 0; i < MAX_LINES; i++) {
            String entry = "\u00a7" + i;
            Team t = b.getTeam("l" + i);
            if (i < total) {
                if (t != null) t.prefix(lines.get(i));
                o.getScore(entry).setScore(total - i);
            } else {
                b.resetScores(entry);
            }
        }
    }

    /** Places the formatted balance on its own line above the player's name, with the rank directly beside their name. */
    private void nameTag(Scoreboard b, Player target) {
        String name = teamName(target.getUniqueId());
        Team t = b.getTeam(name);
        if (t == null) {
            t = b.registerNewTeam(name);
            t.addEntry(target.getName());
        }

        String rank = getRankName(target.getUniqueId());
        if (rank.equals("OWNER")) {
            t.prefix(Component.text("[OWNER] ", NamedTextColor.RED, TextDecoration.BOLD));
        } else if (rank.equals("MEDIA")) {
            t.prefix(Component.text("[▶ MEDIA] ", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD));
        } else {
            t.prefix(Component.empty());
        }

        // Clear horizontal suffix so balance is no longer spaced out beside the name
        t.suffix(Component.empty());

        Objective below = b.getObjective("bal_tag");
        if (below != null) {
            Score score = below.getScore(target.getName());
            score.setScore(0);
            score.numberFormat(NumberFormat.fixed(
                    Component.text(EconomyPlugin.format(plugin.getBalance(target.getUniqueId())), NamedTextColor.GREEN)
            ));
        }
    }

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
