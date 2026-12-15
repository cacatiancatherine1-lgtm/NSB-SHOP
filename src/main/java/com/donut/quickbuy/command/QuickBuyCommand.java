
package com.donut.quickbuy.command;

import com.donut.quickbuy.QuickBuyPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class QuickBuyCommand implements CommandExecutor {
    private final QuickBuyPlugin plugin;

    public QuickBuyCommand(QuickBuyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Players only.");
            return true;
        }
        plugin.getQuickBuyGUI().openMainMenu(player);
        return true;
    }
}
