package com.yourserver.economy;

import org.bukkit.Material;
import org.bukkit.block.Container;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PriceManager {

    private static final Map<String, Double> FIXED = new HashMap<>();

    private static void p(double value, String... names) {
        for (String n : names) FIXED.put(n, value);
    }

    static {
        p(1, "STICK", "SNOWBALL", "BONE_MEAL", "BAMBOO", "KELP", "SEAGRASS", "DIRT", "COARSE_DIRT", "ROOTED_DIRT",
                "COBBLESTONE", "COBBLED_DEEPSLATE", "SAND", "RED_SAND", "GRAVEL", "NETHERRACK", "SHORT_GRASS",
                "TALL_GRASS", "FERN", "LARGE_FERN", "VINE", "LILY_PAD", "DEAD_BUSH", "ROTTEN_FLESH", "SNOW",
                "WHEAT_SEEDS", "BEETROOT_SEEDS", "PUMPKIN_SEEDS", "MELON_SEEDS");
        p(2, "EGG", "POTATO", "CARROT", "BEETROOT", "WHEAT", "POISONOUS_POTATO", "SWEET_BERRIES", "MELON_SLICE",
                "DRIED_KELP", "CLAY_BALL", "FLINT", "BOWL", "TORCH", "LEVER", "IRON_NUGGET", "ICE", "TUFF",
                "STONE", "DEEPSLATE", "ANDESITE", "DIORITE", "GRANITE", "END_STONE", "BLACKSTONE", "BASALT");
        p(3, "SUGAR", "SUGAR_CANE", "CACTUS", "STRING", "FEATHER", "BONE", "PAPER", "BRICK", "NETHER_BRICK",
                "COOKIE", "COCOA_BEANS", "GOLD_NUGGET", "GLASS_BOTTLE", "GLOWSTONE_DUST", "ARROW", "SOUL_TORCH",
                "SOUL_SAND", "SOUL_SOIL", "INK_SAC", "LEATHER_HORSE_ARMOR");
        p(4, "SPIDER_EYE", "COD", "COOKED_COD", "REDSTONE_TORCH");
        p(5, "COAL", "REDSTONE", "CHICKEN", "RABBIT", "MUTTON", "SALMON", "BAKED_POTATO", "CANDLE", "WRITTEN_BOOK");
        p(6, "APPLE", "BEEF", "PORKCHOP", "COPPER_INGOT", "LAPIS_LAZULI", "LEATHER");
        p(8, "GUNPOWDER", "SLIME_BALL", "QUARTZ", "AMETHYST_SHARD", "PRISMARINE_SHARD", "PUMPKIN", "TORCHFLOWER",
                "FIREWORK_ROCKET", "FIREWORK_STAR", "COOKED_SALMON");
        p(10, "BREAD", "RAW_IRON", "BOOK", "COOKED_RABBIT", "CHORUS_FRUIT", "PRISMARINE_CRYSTALS");
        p(12, "MELON", "COOKED_CHICKEN", "COOKED_MUTTON", "HONEY_BOTTLE", "MUSHROOM_STEW", "BEETROOT_SOUP", "CHEST", "GLOWSTONE");
        p(15, "COOKED_BEEF", "COOKED_PORKCHOP", "IRON_INGOT", "BUCKET", "LANTERN", "MAGMA_CREAM", "PUFFERFISH",
                "WRITABLE_BOOK", "WIND_CHARGE", "REPEATER", "FISHING_ROD");
        p(18, "RAW_GOLD", "PUMPKIN_PIE", "HAY_BLOCK");
        p(20, "PHANTOM_MEMBRANE", "COBWEB", "FILLED_MAP", "MAP", "SHEARS", "SOUL_LANTERN", "SUSPICIOUS_STEW", "DISPENSER");
        p(25, "GOLD_INGOT", "BLAZE_ROD", "MILK_BUCKET", "SEA_LANTERN", "RABBIT_STEW", "BOW", "FLINT_AND_STEEL");
        p(30, "ENDER_PEARL", "ARMADILLO_SCUTE", "TURTLE_SCUTE", "SCUTE", "OBSERVER", "PISTON", "SPYGLASS",
                "DAYLIGHT_DETECTOR", "LECTERN");
        p(40, "RABBIT_FOOT", "BREEZE_ROD", "EXPERIENCE_BOTTLE", "CAKE", "BOOKSHELF", "STICKY_PISTON",
                "SHIELD", "COMPASS", "CROSSBOW", "BLUE_ICE", "OBSIDIAN", "COMPARATOR");
        p(45, "ENDER_EYE", "BREWING_STAND", "COAL_BLOCK", "REDSTONE_BLOCK");
        p(50, "GOLDEN_CARROT");
        p(54, "COPPER_BLOCK", "LAPIS_BLOCK");
        p(60, "TNT", "GHAST_TEAR", "NAUTILUS_SHELL", "POTION", "CLOCK");
        p(72, "SLIME_BLOCK");
        p(80, "EMERALD");
        p(90, "CRYING_OBSIDIAN");
        p(100, "NAME_TAG", "CAULDRON", "HOPPER", "SCULK_SENSOR", "DISC_FRAGMENT_5");
        p(120, "DIAMOND", "SPLASH_POTION", "SCULK_CATALYST");
        p(135, "IRON_BLOCK");
        p(150, "SCULK_SHRIEKER");
        p(200, "ANVIL", "SADDLE", "SPONGE", "WET_SPONGE", "ECHO_SHARD");
        p(225, "GOLD_BLOCK");
        p(300, "NETHERITE_SCRAP", "OMINOUS_BOTTLE", "WOLF_ARMOR");
        p(350, "ANCIENT_DEBRIS");
        p(400, "ENDER_CHEST", "RESPAWN_ANCHOR", "SHULKER_SHELL", "LINGERING_POTION");
        p(450, "GOLDEN_APPLE");
        p(500, "ENCHANTED_BOOK", "TRIAL_KEY");
        p(720, "EMERALD_BLOCK");
        p(800, "ENCHANTING_TABLE", "END_CRYSTAL", "NETHERITE_UPGRADE_SMITHING_TEMPLATE");
        p(1080, "DIAMOND_BLOCK");
        p(1400, "NETHERITE_INGOT");
        p(1500, "LODESTONE", "WITHER_SKELETON_SKULL", "RECOVERY_COMPASS", "OMINOUS_TRIAL_KEY");
        p(2500, "HEAVY_CORE");
        p(3000, "HEART_OF_THE_SEA");
        p(4000, "TRIDENT");
        p(5000, "TOTEM_OF_UNDYING");
        p(6000, "CONDUIT", "MACE");
        p(8000, "NETHER_STAR");
        p(10000, "SPAWNER", "TRIAL_SPAWNER");
        p(12000, "BEACON");
        p(12600, "NETHERITE_BLOCK");
        p(15000, "ENCHANTED_GOLDEN_APPLE");
        p(20000, "DRAGON_HEAD");
        p(25000, "ELYTRA");
        p(100000, "DRAGON_EGG");
        p(90, "RAW_IRON_BLOCK");
        p(162, "RAW_GOLD_BLOCK");
        p(36, "RAW_COPPER_BLOCK");
        p(32, "QUARTZ_BLOCK", "AMETHYST_BLOCK");
        p(27, "BONE_BLOCK");
        p(48, "HONEY_BLOCK");
        p(30, "GLISTERING_MELON_SLICE");
    }

    private static final String[] SUFFIXES = {
            "_LOG", "_STEM", "_WOOD", "_HYPHAE", "_PLANKS", "_SAPLING", "_PROPAGULE", "_LEAVES", "_WOOL", "_CARPET",
            "_BED", "_CONCRETE_POWDER", "_CONCRETE", "_GLAZED_TERRACOTTA", "_TERRACOTTA", "_STAINED_GLASS_PANE",
            "_STAINED_GLASS", "_BANNER", "_DYE", "_CANDLE", "_CHEST_BOAT", "_CHEST_RAFT", "_BOAT", "_RAFT",
            "_HANGING_SIGN", "_SIGN", "_DOOR", "_TRAPDOOR", "_FENCE_GATE", "_FENCE", "_BUTTON", "_PRESSURE_PLATE",
            "_CORAL_BLOCK", "_CORAL_FAN", "_CORAL", "_HEAD", "_SKULL", "_SEEDS", "_RAIL", "_MINECART", "_BUCKET"
    };
    private static final double[] SUFFIX_VALUES = {
            6, 6, 6, 6, 2, 3, 3, 1, 4, 2,
            20, 2, 2, 6, 3, 1,
            3, 15, 3, 5, 25, 25, 12, 12,
            12, 8, 8, 8, 7, 5, 2, 4,
            8, 8, 8, 300, 300, 1, 6, 50, 20
    };

    private static final String[] SHAPES = {"_SLAB", "_STAIRS", "_WALL"};
    private static final double[] SHAPE_FACTORS = {0.5, 0.75, 1.0};

    private static final String[] PREFIXES = {"WAXED_", "EXPOSED_", "WEATHERED_", "OXIDIZED_", "STRIPPED_",
            "INFESTED_", "POLISHED_", "CHISELED_", "CRACKED_", "MOSSY_", "SMOOTH_", "CUT_"};
    private static final double[] PREFIX_FACTORS = {1, 1, 1, 1, 1, 1, 1.3, 1.3, 1.2, 1.2, 1.2, 1.2};

    private static final String[] TIERS = {"WOODEN", "STONE", "COPPER", "IRON", "GOLDEN", "DIAMOND", "NETHERITE"};
    private static final double[] TOOL_BASE = {4, 4, 15, 50, 70, 400, 1800};
    private static final Map<String, Double> TOOL_FACTORS = Map.of(
            "PICKAXE", 1.0, "AXE", 1.0, "SWORD", 0.67, "SHOVEL", 0.34, "HOE", 0.67, "SPEAR", 0.67);

    private static final String[] ARMOR_TIERS = {"LEATHER", "CHAINMAIL", "COPPER", "IRON", "GOLDEN", "DIAMOND", "TURTLE"};
    private static final double[] ARMOR_UNIT = {5, 20, 6, 15, 25, 120, 30};
    private static final Map<String, Integer> ARMOR_PIECES = Map.of(
            "HELMET", 5, "CHESTPLATE", 8, "LEGGINGS", 7, "BOOTS", 4);

    private static final Map<String, Double> ORES = Map.of(
            "COAL", 5.0, "IRON", 10.0, "COPPER", 4.0, "GOLD", 18.0, "REDSTONE", 20.0,
            "LAPIS", 36.0, "DIAMOND", 130.0, "EMERALD", 90.0, "NETHER_GOLD", 15.0, "NETHER_QUARTZ", 10.0);

    private final EconomyPlugin plugin;
    private final Map<Material, Double> cache = new ConcurrentHashMap<>();
    private final Map<Material, Double> inflation = new ConcurrentHashMap<>();
    private final Map<String, Long> recentPairSales = new ConcurrentHashMap<>();
    private final File inflationFile;

    public PriceManager(EconomyPlugin plugin) {
        this.plugin = plugin;
        this.inflationFile = new File(plugin.getDataFolder(), "inflation.yml");
        if (inflationFile.exists()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(inflationFile);
            for (String key : yaml.getKeys(false)) {
                Material m = Material.matchMaterial(key);
                if (m != null) inflation.put(m, Math.max(1.0, yaml.getDouble(key, 1.0)));
            }
        }
    }

    public double multiplier(Material m) {
        return inflation.getOrDefault(m, 1.0);
    }

    private double rawShopUnit(Material m) {
        double base = baseValue(m);
        if (base <= 0) return 0;
        if (plugin.getConfig().contains("shop-prices." + m.name())) {
            return plugin.getConfig().getDouble("shop-prices." + m.name());
        }
        return base * plugin.getConfig().getDouble("shop.buy-markup", 1.5);
    }

    /**
     * Called ONLY when a player actually purchases an item on /ah.
     * Increases inflation gradually by +5% per completed sale until it reaches the sold AH price,
     * with anti-wash-trading cooldowns between the same buyer and seller.
     */
    public synchronized void recordMarketActivity(Material m, double unitPrice, double weight) {
    // Unfulfilled listings/orders do not inflate prices
}

public synchronized void recordSale(Material m, double unitPrice) {
    recordCompletedSale(m, unitPrice, null, null);
}
   public synchronized void recordCompletedSale(Material m, double soldUnitPrice, UUID buyer, UUID seller) {
        if (!plugin.getConfig().getBoolean("inflation.enabled", true)) return;
        if (buyer != null && buyer.equals(seller)) return;

        // Prevent two players from trading the same item back and forth to manipulate prices
        if (buyer != null && seller != null) {
            String pairKey = (buyer.compareTo(seller) < 0 ? buyer + ":" + seller : seller + ":" + buyer) + ":" + m.name();
            long now = System.currentTimeMillis();
            Long lastTrade = recentPairSales.get(pairKey);
            if (lastTrade != null && (now - lastTrade) < 10 * 60_000L) {
                return;
            }
            recentPairSales.put(pairKey, now);
        }

        double raw = rawShopUnit(m);
        if (raw <= 0) return;

        double currentMult = multiplier(m);
        double currentShopPrice = raw * currentMult;
        double stepPercent = plugin.getConfig().getDouble("inflation.step-percent", 5.0);
        double maxMult = plugin.getConfig().getDouble("inflation.max-multiplier", 50.0);

        if (soldUnitPrice > currentShopPrice) {
            // INFLATE UP: Buyer paid MORE than current /shop price
            double targetMult = Math.min((soldUnitPrice * 1.05) / raw, maxMult);
            if (targetMult <= currentMult) return;

            double nextMult = Math.min(targetMult, currentMult * (1.0 + (stepPercent / 100.0)));
            inflation.put(m, nextMult);
            saveInflation();
        } else if (soldUnitPrice < currentShopPrice && currentMult > 1.0) {
            // DEFLATE DOWN: Buyer bought for LESS than current inflated /shop price (floor = 1.0x base price)
            double targetMult = Math.max(1.0, (soldUnitPrice * 1.05) / raw);
            if (targetMult >= currentMult) return;

            double nextMult = Math.max(targetMult, currentMult * (1.0 - (stepPercent / 100.0)));
            inflation.put(m, nextMult);
            saveInflation();
        }
       
        double raw = rawShopUnit(m);
        if (raw <= 0) return;

        double currentMult = multiplier(m);
        double currentShopPrice = raw * currentMult;

        // Only inflate if the buyer actually paid MORE than the current /shop price
        if (soldUnitPrice <= currentShopPrice) return;

        // Target multiplier is the sold price (+5% buffer above AH)
        double targetMult = (soldUnitPrice * 1.05) / raw;

        // Cap maximum multiplier so a single glitched sale can never break the server economy
        double maxMult = plugin.getConfig().getDouble("inflation.max-multiplier", 50.0);
        targetMult = Math.min(targetMult, maxMult);
        if (targetMult <= currentMult) return;

        // Gradual +5% step per completed purchase (e.g. 1.00 -> 1.05 -> 1.1025...)
        double stepPercent = plugin.getConfig().getDouble("inflation.step-percent", 5.0);
        double nextMult = currentMult * (1.0 + (stepPercent / 100.0));

        // Do not overshoot the actual sold price
        if (nextMult > targetMult) {
            nextMult = targetMult;
        }

        inflation.put(m, nextMult);
        saveInflation();
    }

    public synchronized void saveInflation() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<Material, Double> e : inflation.entrySet()) yaml.set(e.getKey().name(), e.getValue());
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(inflationFile);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save inflation: " + ex.getMessage());
        }
    }

    public long buyUnit(Material m) {
        double raw = rawShopUnit(m);
        if (raw <= 0) return 0;
        double price = raw * multiplier(m);
        return Math.max(1, (long) Math.ceil(price));
    }

    public ItemStack[] containerContents(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof BlockStateMeta bs && bs.hasBlockState()
                && bs.getBlockState() instanceof Container c && !c.getInventory().isEmpty()) {
            return c.getInventory().getContents();
        }
        return null;
    }

    public double containerValue(ItemStack item) {
        ItemStack[] contents = containerContents(item);
        if (contents == null) return 0;
        double total = 0;
        for (ItemStack it : contents) {
            if (it == null || it.getType().isAir()) continue;
            total += sellValue(it);
        }
        return total;
    }

    public void emptySellable(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return;
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof BlockStateMeta bs && bs.hasBlockState() && bs.getBlockState() instanceof Container c) {
            Inventory ci = c.getInventory();
            for (int i = 0; i < ci.getSize(); i++) {
                ItemStack in = ci.getItem(i);
                if (in != null && !in.getType().isAir() && sellValue(in) > 0) ci.setItem(i, null);
            }
            bs.setBlockState(c);
            item.setItemMeta(bs);
        }
    }

    public double baseValue(Material m) {
        String n = m.name();
        if (n.startsWith("LEGACY_") || m.isAir() || !m.isItem()) return 0;
        return cache.computeIfAbsent(m, this::compute);
    }

    public double sellUnit(ItemStack item) {
        if (item == null || item.getType().isAir()) return 0;
        double base = baseValue(item.getType());
        if (base <= 0) return 0;

        ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;
        if (meta != null && holdsContents(meta)) return 0;

        // Scales strictly with earned inflation from completed /ah sales
        double value = base * (plugin.getConfig().getDouble("sell.payout-percent", 100.0) / 100.0)
                * multiplier(item.getType());

        if (meta instanceof Damageable d && item.getType().getMaxDurability() > 0) {
            double left = 1.0 - d.getDamage() / (double) item.getType().getMaxDurability();
            value *= Math.max(0.1, left);
        }
        if (meta != null && meta.hasEnchants()) {
            value *= 1.0 + 0.25 * meta.getEnchants().size();
        }
        if (meta instanceof EnchantmentStorageMeta es && es.hasStoredEnchants()) {
            value *= 1.0 + 0.5 * es.getStoredEnchants().size();
        }

        // Never allow /sell payout to exceed 85% of /shop buy price (blocks infinite buy -> /sell money loops)
        long shopBuy = buyUnit(item.getType());
        if (shopBuy > 0 && value > shopBuy * 0.85) {
            value = shopBuy * 0.85;
        }
        return value;
    }

    public double sellValue(ItemStack item) {
        if (item == null) return 0;
        return sellUnit(item) * item.getAmount();
    }

    private boolean holdsContents(ItemMeta meta) {
        if (meta instanceof BundleMeta b && b.hasItems()) return true;
        if (meta instanceof BlockStateMeta bs && bs.hasBlockState()
                && bs.getBlockState() instanceof Container c && !c.getInventory().isEmpty()) return true;
        return false;
    }

    private double compute(Material m) {
        String n = m.name();
        if (plugin.getConfig().contains("prices." + n)) return plugin.getConfig().getDouble("prices." + n);
        if (plugin.getConfig().contains("sell-prices." + n)) return plugin.getConfig().getDouble("sell-prices." + n);
        return Math.max(0.25, estimate(m, 0));
    }

    private double estimate(Material m, int depth) {
        String n = m.name();
        Double fixed = FIXED.get(n);
        if (fixed != null) return fixed;
        if (depth > 6) return m.isBlock() ? 2 : 4;

        if (n.endsWith("_SPAWN_EGG")) return 2500;
        if (n.startsWith("MUSIC_DISC_")) return 600;
        if (n.endsWith("_SMITHING_TEMPLATE")) return 300;
        if (n.endsWith("_POTTERY_SHERD")) return 150;
        if (n.endsWith("_BANNER_PATTERN")) return 200;
        if (n.endsWith("_SHULKER_BOX") || n.equals("SHULKER_BOX")) return 820;
        if (n.endsWith("_HORSE_ARMOR")) return 400;

        Double gear = gearValue(n);
        if (gear != null) return gear;

        if (n.endsWith("_ORE")) return oreValue(n);

        for (int i = 0; i < SUFFIXES.length; i++) {
            if (n.endsWith(SUFFIXES[i])) return SUFFIX_VALUES[i];
        }

        Double derived = derive(n, depth);
        if (derived != null) return derived;

        return m.isBlock() ? 2 : 4;
    }

    private Double gearValue(String n) {
        int us = n.indexOf('_');
        if (us < 0) return null;
        String tier = n.substring(0, us);
        String rest = n.substring(us + 1);

        Double toolFactor = TOOL_FACTORS.get(rest);
        if (toolFactor != null) {
            for (int i = 0; i < TIERS.length; i++) {
                if (TIERS[i].equals(tier)) return TOOL_BASE[i] * toolFactor;
            }
        }
        Integer pieces = ARMOR_PIECES.get(rest);
        if (pieces != null) {
            if (tier.equals("NETHERITE")) return 120.0 * pieces + 1400;
            for (int i = 0; i < ARMOR_TIERS.length; i++) {
                if (ARMOR_TIERS[i].equals(tier)) return ARMOR_UNIT[i] * pieces;
            }
        }
        return null;
    }

    private double oreValue(String n) {
        String s = n.substring(0, n.length() - 4);
        if (s.startsWith("DEEPSLATE_")) s = s.substring(10);
        Double v = ORES.get(s);
        return v != null ? v : 10;
    }

    private Double derive(String n, int depth) {
        for (int i = 0; i < SHAPES.length; i++) {
            if (n.endsWith(SHAPES[i])) {
                Double base = lookupBase(n.substring(0, n.length() - SHAPES[i].length()), depth + 1);
                if (base != null) return base * SHAPE_FACTORS[i];
            }
        }
        for (int i = 0; i < PREFIXES.length; i++) {
            if (n.startsWith(PREFIXES[i])) {
                Double base = lookupBase(n.substring(PREFIXES[i].length()), depth + 1);
                if (base != null) return base * PREFIX_FACTORS[i];
            }
        }
        return null;
    }

    private Double lookupBase(String stem, int depth) {
        String[] candidates = {stem, stem + "_BLOCK", stem + "S", stem + "_PLANKS", stem + "_BRICKS"};
        for (String c : candidates) {
            Material cm = Material.matchMaterial(c);
            if (cm != null && cm.isItem() && !cm.isAir()) return estimate(cm, depth);
        }
        return null;
    }
}
