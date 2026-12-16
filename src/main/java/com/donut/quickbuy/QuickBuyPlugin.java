package com.donut.quickbuy;

import com.donut.quickbuy.command.QuickBuyCommand;
import com.donut.quickbuy.dialog.ItemDialogMenu;
import com.donut.quickbuy.dialog.QuantityDialogMenu;
import com.donut.quickbuy.gui.QuickBuyGUI;
import com.donut.quickbuy.manager.DataManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class QuickBuyPlugin extends JavaPlugin {
    private DataManager dataManager;
    private Object economyManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.dataManager = new DataManager(this);
        invokeDataLoad(this.dataManager);

        this.economyManager = initEconomyManager();

        getServer().getPluginManager().registerEvents(new QuickBuyGUI(this), this);
        getServer().getPluginManager().registerEvents(new ItemDialogMenu(this), this);
        getServer().getPluginManager().registerEvents(new QuantityDialogMenu(this), this);

        QuickBuyCommand commandExecutor = new QuickBuyCommand(this);
        if (getCommand("quickbuy") != null) {
            getCommand("quickbuy").setExecutor(commandExecutor);
        }
        if (getCommand("shop") != null) {
            getCommand("shop").setExecutor(commandExecutor);
        }

        getLogger().info("QuickBuy plugin enabled.");
    }

    @Override
    public void onDisable() {
        if (this.dataManager != null) {
            for (String methodName : new String[]{"saveAll", "save", "savePlayerData"}) {
                try {
                    Method m = this.dataManager.getClass().getMethod(methodName);
                    m.invoke(this.dataManager);
                    break;
                } catch (Exception ignored) {
                }
            }
        }
        getLogger().info("QuickBuy plugin disabled.");
    }

    public DataManager getDataManager() {
        return this.dataManager;
    }

    public EconomyBridge getEconomyManager() {
        return new EconomyBridge(this.economyManager);
    }

    private void invokeDataLoad(DataManager manager) {
        if (manager == null) return;
        for (String methodName : new String[]{"loadAll", "load", "reload", "loadConfig", "init"}) {
            try {
                Method m = manager.getClass().getMethod(methodName);
                m.invoke(manager);
                return;
            } catch (Exception ignored) {
            }
        }
    }

    private Object initEconomyManager() {
        try {
            Class<?> econClass = Class.forName("com.donut.quickbuy.economy.EconomyManager");
            var ctor = econClass.getConstructor(QuickBuyPlugin.class);
            Object instance = ctor.newInstance(this);
            try {
                Method setup = econClass.getMethod("setupEconomy");
                setup.invoke(instance);
            } catch (NoSuchMethodException ignored) {
            }
            return instance;
        } catch (Exception e) {
            getLogger().warning("EconomyManager fallback active: " + e.getMessage());
            return null;
        }
    }

    public static class EconomyBridge {
        private final Object delegate;

        public EconomyBridge(Object delegate) {
            this.delegate = delegate;
        }

        public double getBalance(org.bukkit.entity.Player player) {
            if (delegate == null) return 0.0;
            try {
                Method m = delegate.getClass().getMethod("getBalance", org.bukkit.entity.Player.class);
                Object out = m.invoke(delegate, player);
                if (out instanceof Number n) return n.doubleValue();
            } catch (Exception ignored) {
            }
            try {
                Field f = delegate.getClass().getDeclaredField("balance");
                f.setAccessible(true);
                Object out = f.get(delegate);
                if (out instanceof Number n) return n.doubleValue();
            } catch (Exception ignored) {
            }
            return 0.0;
        }

        public boolean withdraw(org.bukkit.entity.Player player, double amount) {
            if (delegate == null) return false;
            for (String methodName : new String[]{"withdraw", "withdrawPlayer", "takeBalance"}) {
                try {
                    Method m = delegate.getClass().getMethod(methodName, org.bukkit.entity.Player.class, double.class);
                    Object out = m.invoke(delegate, player, amount);
                    if (out instanceof Boolean b) return b;
                    return true;
                } catch (NoSuchMethodException ignored) {
                } catch (Exception e) {
                    return false;
                }
            }
            return false;
        }
    }
}
