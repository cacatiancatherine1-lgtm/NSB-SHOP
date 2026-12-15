package com.donut.quickbuy.gui;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.model.ShopItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.DecimalFormat;
import java.util.*;

public class QuickBuyGUI implements Listener {
    private final QuickBuyPlugin plugin;
    private final Set<UUID> editMode = new HashSet<>();
    private final Map<UUID, Map<Integer, String>> tempLayouts = new HashMap<>();

    public QuickBuyGUI(QuickBuyPlugin plugin) {
        this.plugin = plugin;
    }

    private Component color(String text) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(text);
    }

    private String formatPrice(double amount) {
        if (amount >= 1_000_000) return new DecimalFormat("#.##").format(amount / 1_000_000) + "M";
        if (amount >= 1_000) return new DecimalFormat("#.##").format(amount / 1_000) + "K";
        return new DecimalFormat("#.##").format(amount);
    }

    private double getBalance(Player player) {
        Economy econ = plugin.getEconomy();
        if (econ != null) return econ.getBalance(player);
        return plugin.getDataManager().getLocalBalance(player.getUniqueId());
    }

    private void withdraw(Player player, double amount) {
        Economy econ = plugin.getEconomy();
        if (econ != null) {
            econ.withdrawPlayer(player, amount);
        } else {
            plugin.getDataManager().withdrawLocalBalance(player.getUniqueId(), amount);
        }
    }

    public void openMainMenu(Player player) {
        UUID uuid = player.getUniqueId();
        boolean isEditing = editMode.contains(uuid);
        Inventory inv = Bukkit.createInventory(null, 54, Component.text("Quick Buy"));

        Map<Integer, String> layout = isEditing
                ? tempLayouts.computeIfAbsent(uuid, k -> new HashMap<>(plugin.getDataManager().getPlayerLayout(uuid)))
                : plugin.getDataManager().getPlayerLayout(uuid);

        // Slots 0-44: Quick Buy slots (empty air slots when unassigned)
        for (int i = 0; i < 45; i++) {
            if (layout.containsKey(i)) {
                ShopItem item = plugin.getDataManager().getItem(layout.get(i));
                if (item != null) {
                    ItemStack stack = new ItemStack(item.material());
                    ItemMeta meta = stack.getItemMeta();
                    meta.displayName(color(item.displayName()));
                    List<Component> lore = new ArrayList<>();
                    lore.add(color("&7$" + formatPrice(item.price())));
                    if (isEditing) {
                        lore.add(color("&cClick to remove"));
                    }
                    meta.lore(lore);
                    stack.setItemMeta(meta);
                    inv.setItem(i, stack);
                }
            }
        }

        // Row 6 (Slots 45-53): Bottom navigation bar
        // Slots 45, 46, and 52 remain empty
        inv.setItem(47, createButton(Material.HOPPER, "&aFilter",
                List.of("&7Quick utility button")));
        inv.setItem(48, createButton(Material.ENDER_CHEST, "&5Ender Chest",
                List.of("&7Quick utility button")));
        inv.setItem(49, createButton(Material.ANVIL, "&eSearch / Browse",
                List.of("&7Quick utility button")));
        inv.setItem(50, createButton(Material.OAK_SIGN, "&bSearch",
                List.of("&7Quick utility button")));
        inv.setItem(51, createButton(Material.CHEST, "&6Shop",
                List.of("&7Balance: &a$" + formatPrice(getBalance(player)))));

        if (isEditing) {
            inv.setItem(53, createButton(Material.DEBUG_STICK, "&aEdit",
                    List.of("&7Click to save changes")));
        } else {
            inv.setItem(53, createButton(Material.DEBUG_STICK, "&eEdit",
                    List.of("&7Click to edit Quick Buy")));
        }

        player.openInventory(inv);
    }

    private ItemStack createButton(Material mat, String name, List<String> loreLines) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(color(name));
        List<Component> lore = new ArrayList<>();
        for (String line : loreLines) lore.add(color(line));
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player player)) return;
        String title = LegacyComponentSerializer.legacySection().serialize(e.getView().title());
        if (!title.equals("Quick Buy")) return;

        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= 54) return;

        UUID uuid = player.getUniqueId();
        boolean isEditing = editMode.contains(uuid);

        // Toggle Edit / Save on Slot 53
        if (slot == 53) {
            if (isEditing) {
                Map<Integer, String> updated = tempLayouts.remove(uuid);
                if (updated != null) {
                    plugin.getDataManager().setPlayerLayout(uuid, updated);
                }
                editMode.remove(uuid);
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
            } else {
                editMode.add(uuid);
                tempLayouts.put(uuid, new HashMap<>(plugin.getDataManager().getPlayerLayout(uuid)));
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
            }
            openMainMenu(player);
            return;
        }

        // Bottom bar buttons (47-51)
        if (slot >= 47 && slot <= 51) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
            return;
        }

        // Quick Buy slots (0-44)
        if (slot < 45) {
            if (isEditing) {
                Map<Integer, String> layout = tempLayouts.get(uuid);
                if (layout != null && layout.containsKey(slot)) {
                    layout.remove(slot);
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.8f);
                    openMainMenu(player);
                }
            } else {
                Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(uuid);
                if (!layout.containsKey(slot)) return;
                ShopItem shopItem = plugin.getDataManager().getItem(layout.get(slot));
                if (shopItem == null) return;

                if (getBalance(player) < shopItem.price()) {
                    player.sendMessage(color("&cInsufficient funds! You need $" + formatPrice(shopItem.price()) + "."));
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                    return;
                }

                if (player.getInventory().firstEmpty() == -1) {
                    player.sendMessage(color("&cYour inventory is full!"));
                    return;
                }

                withdraw(player, shopItem.price());
                player.getInventory().addItem(new ItemStack(shopItem.material(), 1));
                player.sendMessage(color("&aPurchased " + shopItem.displayName()
                        + " &afor &e$" + formatPrice(shopItem.price()) + "&a."));
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.5f);
            }
        }
    }
}
