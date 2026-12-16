package com.donut.quickbuy.gui;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.dialog.ItemDialogMenu;
import com.donut.quickbuy.dialog.QuantityDialogMenu;
import com.donut.quickbuy.model.ShopItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

public class QuickBuyGUI implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private final QuickBuyPlugin plugin;
    private final NamespacedKey slotActionKey;
    private final NamespacedKey itemEntryKey;

    public QuickBuyGUI(QuickBuyPlugin plugin) {
        this.plugin = plugin;
        this.slotActionKey = new NamespacedKey(plugin, "quickbuy_action");
        this.itemEntryKey = new NamespacedKey(plugin, "quickbuy_entry");
    }

    public static void open(QuickBuyPlugin plugin, Player player, boolean editMode) {
        QuickBuyHolder holder = new QuickBuyHolder(editMode);
        Component title = LEGACY.deserialize(editMode ? "&8Quick Buy &8(Edit Mode)" : "&8Quick Buy")
                .decoration(TextDecoration.ITALIC, false);
        Inventory inv = Bukkit.createInventory(holder, 54, title);
        holder.setInventory(inv);

        NamespacedKey actionKey = new NamespacedKey(plugin, "quickbuy_action");
        NamespacedKey entryKey = new NamespacedKey(plugin, "quickbuy_entry");
        Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(player.getUniqueId());

        // Populate Quick Buy slots (0-44)
        for (int slot = 0; slot < 45; slot++) {
            String rawEntry = layout.get(slot);
            if (rawEntry == null || rawEntry.isEmpty()) {
                if (editMode) {
                    inv.setItem(slot, createPlaceholderSlot(actionKey));
                }
                continue;
            }

            ParsedEntry parsed = parseEntry(rawEntry);
            ShopItem shopItem = plugin.getDataManager().getItem(parsed.itemId);
            if (shopItem == null) {
                if (editMode) {
                    inv.setItem(slot, createPlaceholderSlot(actionKey));
                }
                continue;
            }

            Material mat = getItemMaterial(shopItem);
            String displayName = getItemDisplayName(shopItem);
            double unitPrice = getItemPrice(shopItem);

            int displayAmount = Math.max(1, Math.min(mat.getMaxStackSize(), parsed.amount));
            double totalPrice = unitPrice * parsed.amount;

            ItemStack stack = new ItemStack(mat, displayAmount);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                meta.displayName(LEGACY.deserialize(displayName).decoration(TextDecoration.ITALIC, false));

                List<Component> lore = new ArrayList<>();
                lore.add(LEGACY.deserialize("&7Amount: &f" + parsed.amount + "x").decoration(TextDecoration.ITALIC, false));
                lore.add(LEGACY.deserialize("&7Unit Price: &a$" + formatMoney(unitPrice)).decoration(TextDecoration.ITALIC, false));
                lore.add(LEGACY.deserialize("&7Total Price: &a$" + formatMoney(totalPrice)).decoration(TextDecoration.ITALIC, false));
                lore.add(Component.empty());

                if (editMode) {
                    lore.add(LEGACY.deserialize("&eLeft-Click &7to change item/amount").decoration(TextDecoration.ITALIC, false));
                    lore.add(LEGACY.deserialize("&cRight-Click &7to remove from slot").decoration(TextDecoration.ITALIC, false));
                } else {
                    lore.add(LEGACY.deserialize("&aLeft-Click &7to buy &f" + parsed.amount + "x").decoration(TextDecoration.ITALIC, false));
                    lore.add(LEGACY.deserialize("&eRight-Click &7to choose custom amount").decoration(TextDecoration.ITALIC, false));
                }

                meta.lore(lore);
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
                meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, "QUICKBUY_SLOT");
                meta.getPersistentDataContainer().set(entryKey, PersistentDataType.STRING, parsed.itemId + ":" + parsed.amount);
                stack.setItemMeta(meta);
            }
            inv.setItem(slot, stack);
        }

        // Fill bottom navigation row (45-53)
        ItemStack filler = createPane(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 45; i < 54; i++) {
            inv.setItem(i, filler);
        }

        inv.setItem(46, createUtilityButton(
                Material.HOPPER,
                "&aSell Items",
                List.of("&7Sell items from your inventory"),
                actionKey,
                "SELL_ITEMS"
        ));

        inv.setItem(47, createUtilityButton(
                Material.ENDER_CHEST,
                "&5Ender Chest",
                List.of("&7Open your Ender Chest"),
                actionKey,
                "ENDER_CHEST"
        ));

        inv.setItem(48, createUtilityButton(
                Material.ANVIL,
                "&bAuction House",
                List.of("&7Browse player auctions"),
                actionKey,
                "AUCTION_HOUSE"
        ));

        inv.setItem(49, createUtilityButton(
                Material.OAK_SIGN,
                "&eSearch Shop",
                List.of("&7Search for any shop item"),
                actionKey,
                "SEARCH_ITEM"
        ));

        inv.setItem(50, createUtilityButton(
                Material.CHEST,
                "&6Shop Categories",
                List.of("&7Browse all shop categories"),
                actionKey,
                "CATEGORIES"
        ));

        inv.setItem(52, createUtilityButton(
                Material.DEBUG_STICK,
                editMode ? "&aEdit Mode: &lON" : "&cEdit Mode: &lOFF",
                List.of(
                        editMode ? "&7Click to finish editing" : "&7Click to customize Quick Buy slots",
                        "&8Assign up to 45 favorite items"
                ),
                actionKey,
                "TOGGLE_EDIT"
        ));

        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory().getHolder() instanceof QuickBuyHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getInventory()) {
            return;
        }

        int slot = event.getSlot();
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;

        ItemMeta meta = clicked.getItemMeta();
        if (meta == null) return;

        String action = meta.getPersistentDataContainer().get(slotActionKey, PersistentDataType.STRING);
        if (action == null) return;

        switch (action) {
            case "TOGGLE_EDIT" -> open(plugin, player, !holder.isEditMode());

            case "EMPTY_SLOT" -> {
                if (holder.isEditMode() && slot >= 0 && slot < 45) {
                    ItemDialogMenu.open(plugin, player, slot, "");
                }
            }

            case "QUICKBUY_SLOT" -> {
                if (slot < 0 || slot >= 45) return;
                String rawEntry = meta.getPersistentDataContainer().get(itemEntryKey, PersistentDataType.STRING);
                if (rawEntry == null) return;

                ParsedEntry parsed = parseEntry(rawEntry);
                ShopItem shopItem = plugin.getDataManager().getItem(parsed.itemId);
                if (shopItem == null) return;

                if (holder.isEditMode()) {
                    if (event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT) {
                        Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(player.getUniqueId());
                        layout.remove(slot);
                        plugin.getDataManager().setPlayerLayout(player.getUniqueId(), layout);
                        player.sendMessage(LEGACY.deserialize("&cRemoved item from Quick Buy slot &e" + slot + "&c."));
                        open(plugin, player, true);
                    } else {
                        ItemDialogMenu.open(plugin, player, slot, "");
                    }
                } else {
                    if (event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT) {
                        QuantityDialogMenu.open(plugin, player, slot, shopItem, false);
                    } else {
                        executeInstantPurchase(player, shopItem, parsed.amount);
                    }
                }
            }

            case "SEARCH_ITEM" -> {
                int firstEmpty = findFirstEmptySlot(player.getUniqueId());
                if (firstEmpty == -1) {
                    player.sendMessage(LEGACY.deserialize("&cYour Quick Buy slots (0-44) are full! Remove an item in Edit Mode first."));
                } else {
                    ItemDialogMenu.open(plugin, player, firstEmpty, "");
                }
            }

            case "ENDER_CHEST" -> player.openInventory(player.getEnderChest());

            case "SELL_ITEMS" -> {
                player.closeInventory();
                player.performCommand("sell");
            }

            case "AUCTION_HOUSE" -> {
                player.closeInventory();
                player.performCommand("ah");
            }

            case "CATEGORIES" -> {
                player.closeInventory();
                player.sendMessage(LEGACY.deserialize("&eUse Edit Mode (Debug Stick) to add items from any category into your Quick Buy!"));
            }
        }
    }

    private void executeInstantPurchase(Player player, ShopItem item, int amount) {
        int maxPurchase = Math.max(1, getItemMaxPurchase(item));
        int clampedAmount = Math.max(1, Math.min(maxPurchase, amount));
        double unitPrice = getItemPrice(item);
        String displayName = getItemDisplayName(item);
        Material mat = getItemMaterial(item);

        double totalCost = unitPrice * clampedAmount;
        double balance = plugin.getEconomyManager().getBalance(player);

        if (balance < totalCost) {
            player.sendMessage(LEGACY.deserialize(
                    "&cInsufficient balance! Needed: &e$" + formatMoney(totalCost)
            ));
            return;
        }

        if (!plugin.getEconomyManager().withdraw(player, totalCost)) {
            player.sendMessage(LEGACY.deserialize("&cTransaction failed. Please try again."));
            return;
        }

        ItemStack purchased = new ItemStack(mat, clampedAmount);
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(purchased);
        if (!leftover.isEmpty() && plugin.getConfig().getBoolean("SETTINGS.DROP-ITEMS-IF-FULL", true)) {
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }

        player.sendMessage(LEGACY.deserialize(
                "&aPurchased &e" + clampedAmount + "x " + displayName + " &afor &e$" + formatMoney(totalCost) + "&a!"
        ));
    }

    private int findFirstEmptySlot(UUID uuid) {
        Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(uuid);
        for (int slot = 0; slot < 45; slot++) {
            if (!layout.containsKey(slot)) {
                return slot;
            }
        }
        return -1;
    }

    private static ItemStack createPlaceholderSlot(NamespacedKey actionKey) {
        ItemStack pane = new ItemStack(Material.LIGHT_GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.displayName(LEGACY.deserialize("&7Empty Quick Buy Slot").decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    LEGACY.deserialize("&eClick to assign an item").decoration(TextDecoration.ITALIC, false)
            ));
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, "EMPTY_SLOT");
            pane.setItemMeta(meta);
        }
        return pane;
    }

    private static ItemStack createUtilityButton(Material material, String name, List<String> loreLines,
                                                   NamespacedKey actionKey, String actionValue) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(LEGACY.deserialize(name).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(LEGACY.deserialize(line).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, actionValue);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack createPane(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(LEGACY.deserialize(name).decoration(TextDecoration.ITALIC, false));
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ParsedEntry parseEntry(String raw) {
        String[] parts = raw.split(":", 2);
        String id = parts[0].trim();
        int amt = 1;
        if (parts.length > 1) {
            try {
                amt = Math.max(1, Integer.parseInt(parts[1].trim()));
            } catch (NumberFormatException ignored) {
                amt = 1;
            }
        }
        return new ParsedEntry(id, amt);
    }

    private static String formatMoney(double amount) {
        if (amount == (long) amount) {
            return String.format("%d", (long) amount);
        }
        return String.format("%.2f", amount);
    }

    private static String getItemDisplayName(ShopItem item) {
        Material mat = getItemMaterial(item);
        Object val = invokeOrField(item, List.of("getDisplayName", "getName", "displayName", "name"), mat.name());
        return String.valueOf(val);
    }

    private static double getItemPrice(ShopItem item) {
        Object val = invokeOrField(item, List.of("getPrice", "getPricePerUnit", "getUnitPrice", "price", "pricePerUnit"), 75.0);
        if (val instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (Exception e) {
            return 75.0;
        }
    }

    private static int getItemMaxPurchase(ShopItem item) {
        Object val = invokeOrField(item, List.of("getMaxPerPurchase", "getMaxQuantity", "maxPerPurchase", "maxQuantity"), 64);
        if (val instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(val));
        } catch (Exception e) {
            return 64;
        }
    }

    private static Material getItemMaterial(ShopItem item) {
        Object val = invokeOrField(item, List.of("getMaterial", "material"), Material.STONE);
        if (val instanceof Material m) return m;
        try {
            return Material.valueOf(String.valueOf(val).toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            return Material.STONE;
        }
    }

    private static Object invokeOrField(Object target, List<String> names, Object fallback) {
        if (target == null) return fallback;
        Class<?> clazz = target.getClass();
        for (String name : names) {
            try {
                Method m = clazz.getMethod(name);
                m.setAccessible(true);
                Object res = m.invoke(target);
                if (res != null) return res;
            } catch (Exception ignored) {
            }
            try {
                Field f = clazz.getDeclaredField(name);
                f.setAccessible(true);
                Object res = f.get(target);
                if (res != null) return res;
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private record ParsedEntry(String itemId, int amount) {
    }

    public static class QuickBuyHolder implements InventoryHolder {
        private final boolean editMode;
        private Inventory inventory;

        public QuickBuyHolder(boolean editMode) {
            this.editMode = editMode;
        }

        public boolean isEditMode() {
            return editMode;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }
    }
    }
