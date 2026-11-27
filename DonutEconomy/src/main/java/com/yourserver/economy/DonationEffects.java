package com.yourserver.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.Random;

/**
 * Server-side donation shoutouts. Triggered when someone uses /pay for $1M or more.
 * Everything is visual only (particles, sounds, fireworks) - no blocks are ever damaged.
 * Every donation shows its name card immediately, and effects run side by side,
 * so no donation is ever skipped or queued behind another one.
 */
public class DonationEffects {

    private final EconomyPlugin plugin;
    private final Random rng = new Random();

    public DonationEffects(EconomyPlugin plugin) {
        this.plugin = plugin;
    }

    public void onPay(Player donor, Player target, long amount) {
        if (amount < 1_000_000L) return;

        String amt = EconomyPlugin.format(amount);
        Location loc = target.getLocation();

        // Name card, instant, for every donation
        Bukkit.broadcast(Component.text("[DONATION] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(donor.getName(), NamedTextColor.YELLOW))
                .append(Component.text(" donated ", NamedTextColor.GRAY))
                .append(Component.text(amt, NamedTextColor.GREEN))
                .append(Component.text(" to ", NamedTextColor.GRAY))
                .append(Component.text(target.getName(), NamedTextColor.YELLOW)));

        Title.Times times = Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(3), Duration.ofMillis(500));
        target.showTitle(Title.title(
                Component.text(donor.getName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text("donated " + amt + " to you!", NamedTextColor.GREEN), times));

        if (amount >= 20_000_000L) {
            for (Player nearby : loc.getNearbyPlayers(64)) {
                if (nearby.equals(target)) continue;
                nearby.showTitle(Title.title(
                        Component.text(donor.getName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                        Component.text("donated " + amt + " to " + target.getName() + "!", NamedTextColor.GREEN),
                        times));
            }
        }

        if (amount >= 1_000_000_000L) apocalypse(loc);
        else if (amount >= 500_000_000L) spaceship(loc);
        else if (amount >= 100_000_000L) blackHole(loc);
        else if (amount >= 50_000_000L) hugeExplosion(loc);
        else if (amount >= 20_000_000L) explosion(loc.clone().add(0, 1, 0));
        else if (amount >= 10_000_000L) fireworks(loc);
        else if (amount >= 5_000_000L) totemBurst(loc);
        else chime(loc);
    }

    // ---------- helpers ----------

    private void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, r, ticks);
    }

    private double rnd(double a, double b) {
        return a + rng.nextDouble() * (b - a);
    }

    private Color randomColor() {
        return Color.fromRGB(rng.nextInt(256), rng.nextInt(256), rng.nextInt(256));
    }

    private void confetti(Location l, int count) {
        World w = l.getWorld();
        for (int i = 0; i < count; i++) {
            w.spawnParticle(Particle.DUST, l, 1, 3, 3, 3, 0, new Particle.DustOptions(randomColor(), 1.6f));
        }
    }

    // ---------- tiers ----------

    private void chime(Location l) {
        World w = l.getWorld();
        w.playSound(l, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        w.spawnParticle(Particle.HAPPY_VILLAGER, l.clone().add(0, 1, 0), 25, 0.6, 0.6, 0.6, 0);
    }

    private void totemBurst(Location l) {
        World w = l.getWorld();
        w.playSound(l, Sound.ITEM_TOTEM_USE, 1.5f, 1f);
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, l.clone().add(0, 1, 0), 100, 0.6, 1, 0.6, 0.4);
    }

    private void fireworks(Location l) {
        World w = l.getWorld();
        for (int i = 0; i < 5; i++) {
            later(i * 6L, () -> {
                Location spot = l.clone().add(rnd(-3, 3), 0, rnd(-3, 3));
                Firework fw = w.spawn(spot, Firework.class, f -> {
                    FireworkMeta meta = f.getFireworkMeta();
                    meta.addEffect(FireworkEffect.builder()
                            .with(FireworkEffect.Type.BALL_LARGE)
                            .withColor(Color.ORANGE, Color.YELLOW)
                            .withFade(Color.WHITE)
                            .trail(true).build());
                    meta.setPower(1);
                    f.setFireworkMeta(meta);
                });
                later(12L, fw::detonate);
            });
        }
    }

    private void explosion(Location l) {
        World w = l.getWorld();
        w.spawnParticle(Particle.EXPLOSION_EMITTER, l, 1);
        w.spawnParticle(Particle.EXPLOSION, l, 30, 1.5, 1, 1.5, 0.1);
        w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 4f, 1f);
    }

    private void hugeExplosion(Location c) {
        World w = c.getWorld();
        Location center = c.clone().add(0, 2, 0);
        w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 5f, 0.5f);
        for (int i = 0; i < 14; i++) {
            later(i * 3L, () -> explosion(center.clone().add(rnd(-8, 8), rnd(0, 6), rnd(-8, 8))));
        }
        later(45L, () -> {
            for (int i = 0; i < 4; i++) w.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1, 2, 2, 2, 0);
            w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 6f, 0.4f);
        });
    }

    private void blackHole(Location c) {
        final World w = c.getWorld();
        final Location center = c.clone().add(0, 3, 0);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t < 60) {
                    // implode: ring of particles shrinking toward the center
                    double r = 6 - (t / 60.0) * 5.5;
                    for (int i = 0; i < 12; i++) {
                        double a = t * 0.4 + i * (Math.PI * 2 / 12);
                        double x = center.getX() + Math.cos(a) * r;
                        double y = center.getY() + Math.sin(a * 2) * 0.5;
                        double z = center.getZ() + Math.sin(a) * r;
                        w.spawnParticle(Particle.SMOKE, x, y, z, 1, 0, 0, 0, 0);
                        if (i % 3 == 0) w.spawnParticle(Particle.PORTAL, x, y, z, 2, 0, 0, 0, 0.1);
                    }
                    w.spawnParticle(Particle.SQUID_INK, center, 4, 0.2, 0.2, 0.2, 0);
                    if (t % 10 == 0) w.playSound(center, Sound.BLOCK_BEACON_AMBIENT, 3f, 0.5f);
                } else if (t == 60) {
                    // explode
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, center, 4, 1.5, 1.5, 1.5, 0);
                    w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 6f, 0.5f);
                } else if (t < 140) {
                    // space debris rain
                    for (int i = 0; i < 15; i++) {
                        Location s = center.clone().add(rnd(-8, 8), rnd(5, 10), rnd(-8, 8));
                        w.spawnParticle(Particle.LARGE_SMOKE, s, 1, 0, -0.3, 0, 0.05);
                        w.spawnParticle(Particle.FLAME, s, 1, 0, -0.3, 0, 0.05);
                    }
                } else {
                    cancel();
                    return;
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void spaceship(Location target) {
        final World w = target.getWorld();
        final Location start = target.clone().add(45, 28, 0);
        final Location end = target.clone().add(0, 2, 0);
        final Vector dir = end.toVector().subtract(start.toVector());
        new BukkitRunnable() {
            int t = 0;
            final int dur = 60;

            @Override
            public void run() {
                if (t > dur) {
                    cancel();
                    crash();
                    return;
                }
                double f = t / (double) dur;
                Location pos = start.clone().add(dir.clone().multiply(f));
                w.spawnParticle(Particle.END_ROD, pos, 8, 0.6, 0.3, 0.6, 0.02);
                w.spawnParticle(Particle.FLAME, pos, 12, 0.3, 0.3, 0.3, 0.05);
                w.spawnParticle(Particle.CLOUD, pos, 6, 0.5, 0.5, 0.5, 0.01);
                if (t % 5 == 0) w.playSound(pos, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 3f, 0.6f);
                t++;
            }

            private void crash() {
                explosion(end);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, end, 5, 2, 2, 2, 0);
                confetti(end, 300);
                w.playSound(end, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 4f, 1f);
                float[] pitches = {0.7f, 0.9f, 1.1f, 1.4f, 1.1f, 1.4f, 1.9f};
                for (int i = 0; i < pitches.length; i++) {
                    final float p = pitches[i];
                    later(i * 4L, () -> w.playSound(end, Sound.BLOCK_NOTE_BLOCK_PLING, 3f, p));
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void apocalypse(Location c) {
        final World w = c.getWorld();
        for (Player pl : c.getNearbyPlayers(64)) {
            pl.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 200, 0, false, false, false));
        }
        w.playSound(c, Sound.ENTITY_WITHER_SPAWN, 5f, 0.5f);
        w.playSound(c, Sound.ENTITY_ENDER_DRAGON_DEATH, 5f, 0.5f);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 120) {
                    cancel();
                    w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 8f, 0.3f);
                    for (int i = 0; i < 10; i++) {
                        w.spawnParticle(Particle.EXPLOSION_EMITTER, c.clone().add(0, 3, 0), 1, 4, 4, 4, 0);
                    }
                    return;
                }
                if (t % 3 == 0) {
                    Location l = c.clone().add(rnd(-18, 18), rnd(0, 10), rnd(-18, 18));
                    explosion(l);
                    if (t % 9 == 0) w.strikeLightningEffect(l);
                }
                double a = t * 0.3;
                for (int i = 0; i < 8; i++) {
                    double ang = a + i * (Math.PI / 4);
                    w.spawnParticle(Particle.LARGE_SMOKE, c.getX() + Math.cos(ang) * 10, c.getY() + 1,
                            c.getZ() + Math.sin(ang) * 10, 2, 0.3, 0.3, 0.3, 0.02);
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }
}
