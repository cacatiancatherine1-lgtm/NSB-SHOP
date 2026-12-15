package com.donut.quickbuy.manager;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.model.ShopItem;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

public class DataManager {
    private final QuickBuyPlugin plugin;
    private final Map<String, ShopItem> catalog = new LinkedHashMap<>();
    private final File playerFile;
    private FileConfiguration playerConfig;

    private static final List<String> HARD_SAFETY_BLOCKLIST = List.of(
            "*_SPAWN_EGG",
            "*NETHERITE*",
            "ENCHANTED_GOLDEN_APPLE",
            "ANCIENT_DEBRIS",
            "BEDROCK",
            "BARRIER",
            "LIGHT",
            "COMMAND_BLOCK",
            "CHAIN_COMMAND_BLOCK",
            "REPEATING_COMMAND_BLOCK",
            "COMMAND_BLOCK_MINECART",
            "STRUCTURE_BLOCK",
            "STRUCTURE_VOID",
            "JIGSAW",
            "DEBUG_STICK",
            "KNOWLEDGE_BOOK",
            "SPAWNER",
            "TRIAL_SPAWNER",
            "VAULT",
            "END_PORTAL_FRAME",
            "END_PORTAL",
            "NETHER_PORTAL",
            "END_GATEWAY",
            "REINFORCED_DEEPSLATE",
            "BUDDING_AMETHYST",
            "DRAGON_EGG",
            "ELYTRA",
            "HEAVY_CORE",
            "MACE"
    );

    public DataManager(QuickBuyPlugin plugin) {
        this.plugin = plugin;
        this.playerFile = new File(plugin.getDataFolder(), "playerdata.yml");
        loadCatalog();
        loadPlayerData();
    }

    private boolean matchesPattern(String value, String pattern) {
        String upperVal = value.toUpperCase(Locale.ROOT);
        String upperPat = pattern.trim().toUpperCase(Locale.ROOT);
        if (upperPat.isEmpty()) return false;
        if (!upperPat.contains("*")) {
            return upperVal.equals(upperPat);
        }
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < upperPat.length(); i++) {
            char c = upperPat.charAt(i);
            if (c == '*') {
                regex.append(".*");
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        regex.append("$");
        return upperVal.matches(regex.toString());
    }

    private boolean matchesAny(String materialName, List<String> patterns) {
        for (String pattern : patterns) {
            if (matchesPattern(materialName, pattern)) {
                return true;
            }
        }
        return false;
    }

    private double clampPrice(double price) {
        return Math.max(50.0, Math.min(100.0, price));
    }

    private boolean isItemAllowed(Material mat, List<String> configBlocklist) {
        if (!mat.isItem() || mat.isLegacy()) return false;
        String name = mat.name();
        if (name.endsWith("_AIR")) return false;
        if (matchesAny(name, HARD_SAFETY_BLOCKLIST)) return false;
        if (matchesAny(name, configBlocklist)) return false;
        return true;
    }

    private String formatDisplayName(String enumName) {
        if ("SPLASH_POTION".equals(enumName)) {
            return "&dSplash Potion (3m)";
        }
        String[] parts = enumName.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder("&f");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) continue;
            sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
            if (i < parts.length - 1) sb.append(" ");
        }
        return sb.toString();
    }

    public void loadCatalog() {
        catalog.clear();
        FileConfiguration cfg = plugin.getConfig();

        double defaultPrice = clampPrice(cfg.getDouble("SETTINGS.DEFAULT-PRICE",
                cfg.getDouble("default-price", 75.0)));
        int defaultMax = cfg.getInt("SETTINGS.DEFAULT-MAX-QUANTITY",
                cfg.getInt("default-max-per-purchase", 64));

        List<String> configBlocklist = new ArrayList<>();
        configBlocklist.addAll(cfg.getStringList("BLOCKLIST"));
        configBlocklist.addAll(cfg.getStringList("blocklist_items"));

        for (String topKey : cfg.getKeys(false)) {
            if (!topKey.endsWith("-MENU")) continue;
            ConfigurationSection itemsSec = cfg.getConfigurationSection(topKey + ".ITEMS");
            if (itemsSec == null) continue;

            for (String entryKey : itemsSec.getKeys(false)) {
                ConfigurationSection entrySec = itemsSec.getConfigurationSection(entryKey);
                if (entrySec == null) continue;

                if (entrySec.isSet("GIVE-ITEM") && !entrySec.getBoolean("GIVE-ITEM")) {
                    continue;
                }

                String matName = entrySec.getString("MATERIAL", entryKey).toUpperCase(Locale.ROOT);
                Material mat = Material.matchMaterial(matName);
                if (mat == null || !isItemAllowed(mat, configBlocklist)) {
                    continue;
                }

                String id = mat.name();
                String displayName = entrySec.getString("DISPLAY-NAME", formatDisplayName(id));
                double rawPrice = entrySec.getDouble("PRICE-PER-UNIT", defaultPrice);
                double price = clampPrice(rawPrice);

                int maxQty = entrySec.getInt("MAX-QUANTITY", defaultMax);
                maxQty = Math.max(1, Math.min(mat.getMaxStackSize(), maxQty));

                catalog.put(id, new ShopItem(id, mat, displayName, price, maxQty));
            }
        }

        plugin.getLogger().info("Loaded " + catalog.size() + " items into QuickBuy catalog.");
    }

    private void loadPlayerData() {
        if (!playerFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                playerFile.createNewFile();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        playerConfig = YamlConfiguration.loadConfiguration(playerFile);
    }

    public void savePlayerData() {
        try {
            playerConfig.save(playerFile);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public Map<Integer, String> getPlayerLayout(UUID uuid) {
        Map<Integer, String> layout = new HashMap<>();
        String path = "layouts." + uuid;
        if (!playerConfig.contains(path)) {
            if (catalog.containsKey("BRICKS")) {
                layout.put(0, "BRICKS");
            }
            return layout;
        }
        ConfigurationSection sec = playerConfig.getConfigurationSection(path);
        if (sec != null) {
            for (String slotStr : sec.getKeys(false)) {
                layout.put(Integer.parseInt(slotStr), sec.getString(slotStr));
            }
        }
        return layout;
    }

    public void setPlayerLayout(UUID uuid, Map<Integer, String> layout) {
        String path = "layouts." + uuid;
        playerConfig.set(path, null);
        for (Map.Entry<Integer, String> entry : layout.entrySet()) {
            playerConfig.set(path + "." + entry.getKey(), entry.getValue());
        }
        savePlayerData();
    }

    public double getLocalBalance(UUID uuid) {
        return playerConfig.getDouble("balances." + uuid, 100000.0);
    }

    public void withdrawLocalBalance(UUID uuid, double amount) {
        double current = getLocalBalance(uuid);
        playerConfig.set("balances." + uuid, Math.max(0, current - amount));
        savePlayerData();
    }

    public Collection<ShopItem> getCatalog() {
        return catalog.values();
    }

    public ShopItem getItem(String id) {
        return catalog.get(id);
    }
}
