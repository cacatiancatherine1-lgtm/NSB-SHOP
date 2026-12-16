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

            int displayAmount = Math.max(1, Math.min(shopItem.getMaterial().getMaxStackSize(), parsed.amount));
            double unitPrice = shopItem.getPrice();
            double totalPrice = unitPrice * parsed.amount;

            ItemStack stack = new ItemStack(shopItem.getMaterial(), displayAmount);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                meta.displayName(LEGACY.deserialize(shopItem.getDisplayName()).decoration(TextDecoration.ITALIC, false));

                List<Component> lore = new ArrayList<>();
                lore.add(LEGACY.deserialize("&7Amount: &f" + parsed.amount + "x").decoration(TextDecoration.ITALIC, false));
                lore.add(LEGACY.deserialize("&7Unit Price: &a$" + formatMoney(unitPrice)).decoration(TextDecoration.ITALIC, false));
                lore.add(LEGACY.deserialize("&7Total Price: &a$" + formatMoney(totalPrice)).decoration(TextDecoration.ITALIC, false));
                lore.add(Component.empty());

                if (editMode) {
                    lore.add(LEGACY.deserialize("&eLeft-Click &7to change item/amount").decoration(TextDecoration.ITAL
