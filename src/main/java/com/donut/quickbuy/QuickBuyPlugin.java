package com.donut.quickbuy;

import com.donut.quickbuy.command.QuickBuyCommand;
import com.donut.quickbuy.gui.QuickBuyGUI;
import com.donut.quickbuy.manager.DataManager;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

public class QuickBuyPlugin extends JavaPlugin {
    private Economy economy;
    private DataManager dataManager;
    private QuickBuyGUI quickBuyGUI;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!setupEconomy()) {
            getLogger().severe("Vault or an Economy plugin (e.g., EssentialsX) not found! Disabling...");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.dataManager = new DataManager(this);
        this.quickBuyGUI = new QuickBuyGUI(this);

        getServer().getPluginManager().registerEvents(quickBuyGUI, this);
        getCommand("quickbuy").setExecutor(new QuickBuyCommand(this));
        getLogger().info("QuickBuy enabled for Leaf 26.3!");
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    public Economy getEconomy() { return economy; }
    public DataManager getDataManager() { return dataManager; }
    public QuickBuyGUI getQuickBuyGUI() { return quickBuyGUI; }
}

