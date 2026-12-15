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

public class DataManager {
    private final QuickBuyPlugin plugin;
    private final Map<String, ShopItem> catalog = new LinkedHashMap<>();
    private final File playerFile;
    private FileConfiguration playerConfig;

    public DataManager(QuickBuyPlugin plugin) {
        this.plugin = plugin;
        this.playerFile = new File(plugin.getDataFolder(), "playerdata.yml");
        loadCatalog();
        loadPlayerData();
    }

    public void loadCatalog() {
        catalog.clear();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("items");
        if (section == null) return;

        for (String key : section.getKeys(false)) {
            Material mat = Material.matchMaterial(key);
            if (mat == null) continue;
            String name = section.getString(key + ".name", "&f" + key);
            double price = section.getDouble(key + ".price", 100.0);
            int max = section.getInt(key + ".max-per-purchase", 64);
            catalog.put(key.toUpperCase(), new ShopItem(key.toUpperCase(), mat, name, price, max));
        }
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

    // Returns map of Slot (0-44) -> Item ID
    public Map<Integer, String> getPlayerLayout(UUID uuid) {
        Map<Integer, String> layout = new HashMap<>();
        String path = uuid.toString();
        if (!playerConfig.contains(path)) {
            // Default starter item (Slot 0 = Acacia Boat gaya sa screenshot)
            if (catalog.containsKey("ACACIA_BOAT")) {
                layout.put(0, "ACACIA_BOAT");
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
        String path = uuid.toString();
        playerConfig.set(path, null);
        for (Map.Entry<Integer, String> entry : layout.entrySet()) {
            playerConfig.set(path + "." + entry.getKey(), entry.getValue());
        }
        savePlayerData();
    }

    public Collection<ShopItem> getCatalog() {
        return catalog.values();
    }

    public ShopItem getItem(String id) {
        return catalog.get(id);
    }
}

