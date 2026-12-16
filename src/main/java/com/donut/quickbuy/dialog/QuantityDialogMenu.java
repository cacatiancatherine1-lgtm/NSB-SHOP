package com.donut.quickbuy.dialog;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.gui.QuickBuyGUI;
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
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class QuantityDialogMenu implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final Map<UUID, PendingSession> PENDING_CHAT = new ConcurrentHashMap<>();

    private final QuickBuyPlugin plugin;
    private final NamespacedKey actionKey;

    public QuantityDialogMenu(QuickBuyPlugin plugin) {
        this.plugin = plugin;
        this.actionKey = new NamespacedKey(plugin, "qty_action");
    }

    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, ShopItem item, boolean forQuickBuySetup) {
        int maxPurchase = Math.max(1, getItemMaxPurchase(item));
        Material mat = getItemMaterial(item);
        String displayName = getItemDisplayName(item);
        double unitPrice = getItemPrice(item);

        QuantityHolder holder = new QuantityHolder(targetSlot, item, forQuickBuySetup, maxPurchase);
        Inventory inv = Bukkit.createInventory(holder, 27,
                LEGACY.deserialize("&8How many to buy?").decoration(TextDecoration.ITALIC, false));
        holder.setInventory(inv);

        NamespacedKey key = new NamespacedKey(plugin, "qty_action");
        ItemStack filler = createPane(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, filler);
        }

        // Center preview item showing "Max per purchase"
        ItemStack preview = new ItemStack(mat, 1);
        ItemMeta pMeta = preview.getItemMeta();
        if (pMeta != null) {
            pMeta.displayName(LEGACY.deserialize(displayName).decoration(TextDecoration.ITALIC, false));
            pMeta.lore(List.of(
                    LEGACY.deserialize("&7Max per purchase: &f" + maxPurchase).decoration(TextDecoration.ITALIC, false),
                    LEGACY.deserialize("&7Unit price: &a$" + formatMoney(unitPrice)).decoration(TextDecoration.ITALIC, false)
            ));
            preview.setItemMeta(pMeta);
        }
        inv.setItem(13, preview);

        // Quick preset buttons: 1, 16, 64 (clamped to maxPurchase)
        inv.setItem(10, createButton(Material.LIME_DYE, "&aBuy / Set 1",
                List.of("&7Amount: &f1"), key, "SET_1"));
        inv.setItem(11, createButton(Material.YELLOW_DYE, "&eBuy / Set " + Math.min(16, maxPurchase),
                List.of("&7Max per purchase: &f" + maxPurchase), key, "SET_16"));
        inv.setItem(12, createButton(Material.ORANGE_DYE, "&6Buy / Set " + Math.min(64, maxPurchase),
                List.of("&7Max per purchase: &f" + maxPurchase), key, "SET_64"));

        // Custom Amount chat prompt
        inv.setItem(14, createButton(Material.NAME_TAG, "&bCustom Amount",
                List.of("&7Type amount in chat (Max: &f" + maxPurchase + "&7)"), key, "CUSTOM_CHAT"));

        // Cancel button
        inv.setItem(22, createButton(Material.RED_STAINED_GLASS_PANE, "&cCancel",
                List.of("&7Return without saving"), key, "CANCEL"));

        // Confirm button ("Add to Quick Buy" or "Buy")
        String confirmText = forQuickBuySetup ? "&fAdd to Quick Buy" : "&aBuy";
        inv.setItem(24, createButton(Material.EMERALD_BLOCK, confirmText,
                List.of("&7Confirm amount &f1"), key, "CONFIRM_1"));

        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory().getHolder() instanceof QuantityHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getInventory()) {
            return;
        }

        ItemStack current = event.getCurrentItem();
        if (current == null || !current.hasItemMeta()) return;
        String action = current.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        if (action == null) return;

        int maxPurchase = holder.maxPurchase;

        switch (action) {
            case "CANCEL" -> {
                if (holder.forQuickBuySetup) {
                    ItemDialogMenu.open(plugin, player, holder.targetSlot, "");
                } else {
                    QuickBuyGUI.open(plugin, player, false);
                }
            }
            case "SET_1", "CONFIRM_1" -> applyAmount(player, holder, 1);
            case "SET_16" -> applyAmount(player, holder, Math.min(16, maxPurchase));
            case "SET_64" -> applyAmount(player, holder, Math.min(64, maxPurchase));
            case "CUSTOM_CHAT" -> {
                player.closeInventory();
                PENDING_CHAT.put(player.getUniqueId(), new PendingSession(
                        holder.targetSlot, holder.item, holder.forQuickBuySetup, maxPurchase
                ));
                player.sendMessage(LEGACY.deserialize(
                        "&eType the &fAmount &ein chat (1 - &f" + maxPurchase + "&e), or type &ccancel&e:"
                ));
            }
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingSession session = PENDING_CHAT.remove(player.getUniqueId());
        if (session == null) return;

        event.setCancelled(true);
        String msg = event.getMessage().trim();

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (msg.equalsIgnoreCase("cancel")) {
                if (session.forQuickBuySetup) {
                    ItemDialogMenu.open(plugin, player, session.targetSlot, "");
                } else {
                    QuickBuyGUI.open(plugin, player, false);
                }
                return;
            }

            int parsed;
            try {
                parsed = Integer.parseInt(msg);
            } catch (NumberFormatException ex) {
                player.sendMessage(LEGACY.deserialize("&cPlease enter a valid number."));
                open(plugin, player, session.targetSlot, session.item, session.forQuickBuySetup);
                return;
            }

            if (parsed < 1) {
                player.sendMessage(LEGACY.deserialize("&cAmount must be at least 1."));
                open(plugin, player, session.targetSlot, session.item, session.forQuickBuySetup);
                return;
            }

            int clamped = Math.min(parsed, session.maxPurchase);
            QuantityHolder tempHolder = new QuantityHolder(
                    session.targetSlot, session.item, session.forQuickBuySetup, session.maxPurchase
            );
            applyAmount(player, tempHolder, clamped);
        });
    }

    private void applyAmount(Player player, QuantityHolder holder, int amount) {
        int clamped = Math.max(1, Math.min(amount, holder.maxPurchase));
        String itemId = getItemId(holder.item);
        String displayName = getItemDisplayName(holder.item);
        double unitPrice = getItemPrice(holder.item);
        Material mat = getItemMaterial(holder.item);

        if (holder.forQuickBuySetup) {
            Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(player.getUniqueId());
            layout.put(holder.targetSlot, itemId + ":" + clamped);
            plugin.getDataManager().setPlayerLayout(player.getUniqueId(), layout);

            player.sendMessage(LEGACY.deserialize(
                    "&aAdded &e" + clamped + "x " + displayName + " &ato Quick Buy!"
            ));
            QuickBuyGUI.open(plugin, player, true);
        } else {
            double totalCost = unitPrice * clamped;
            double balance = plugin.getEconomyManager().getBalance(player);

            if (balance < totalCost) {
                player.sendMessage(LEGACY.deserialize(
                        "&cInsufficient balance! Needed: &e$" + formatMoney(totalCost)
                ));
                QuickBuyGUI.open(plugin, player, false);
                return;
            }

            if (!plugin.getEconomyManager().withdraw(player, totalCost)) {
                player.sendMessage(LEGACY.deserialize("&cTransaction failed. Please try again."));
                QuickBuyGUI.open(plugin, player, false);
                return;
            }

            ItemStack purchased = new ItemStack(mat, clamped);
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(purchased);
            if (!leftover.isEmpty() && plugin.getConfig().getBoolean("SETTINGS.DROP-ITEMS-IF-FULL", true)) {
                for (ItemStack drop : leftover.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), drop);
                }
            }

            player.sendMessage(LEGACY.deserialize(
                    "&aPurchased &e" + clamped + "x " + displayName + " &afor &e$" + formatMoney(totalCost) + "&a!"
            ));
            QuickBuyGUI.open(plugin, player, false);
        }
    }

    private static ItemStack createButton(Material mat, String name, List<String> loreLines,
                                          NamespacedKey key, String action) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(LEGACY.deserialize(name).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(LEGACY.deserialize(line).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, action);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack createPane(Material mat, String name) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(LEGACY.deserialize(name).decoration(TextDecoration.ITALIC, false));
            item.setItemMeta(meta);
        }
        return item;
    }

    private static String formatMoney(double val) {
        if (val == (long) val) {
            return String.format("%d", (long) val);
        }
        return String.format("%.2f", val);
    }

    // Safe reflection helpers for ShopItem fields/getters
    private static String getItemId(ShopItem item) {
        Object val = invokeOrField(item, List.of("getId", "getItemId", "id", "itemId"), "UNKNOWN");
        return String.valueOf(val);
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

    private record PendingSession(int targetSlot, ShopItem item, boolean forQuickBuySetup, int maxPurchase) {
    }

    public static class QuantityHolder implements InventoryHolder {
        private final int targetSlot;
        private final ShopItem item;
        private final boolean forQuickBuySetup;
        private final int maxPurchase;
        private Inventory inventory;

        public QuantityHolder(int targetSlot, ShopItem item, boolean forQuickBuySetup, int maxPurchase) {
            this.targetSlot = targetSlot;
            this.item = item;
            this.forQuickBuySetup = forQuickBuySetup;
            this.maxPurchase = maxPurchase;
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
