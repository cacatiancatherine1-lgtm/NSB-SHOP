package com.donut.quickbuy.command;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.gui.QuickBuyGUI;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Method;

public class QuickBuyCommand implements CommandExecutor {
    private final QuickBuyPlugin plugin;

    public QuickBuyCommand(QuickBuyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use this command.");
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!player.hasPermission("quickbuy.admin")) {
                player.sendMessage("§cYou do not have permission to reload QuickBuy.");
                return true;
            }
            plugin.reloadConfig();
            if (plugin.getDataManager() != null) {
                try {
                    Method loadAll = plugin.getDataManager().getClass().getMethod("loadAll");
                    loadAll.invoke(plugin.getDataManager());
                } catch (Exception ignored) {
                }
            }
            player.sendMessage("§aQuickBuy configuration reloaded.");
            return true;
        }

        boolean editMode = args.length > 0 && args[0].equalsIgnoreCase("edit");
        QuickBuyGUI.open(plugin, player, editMode);
        return true;
    }
}
