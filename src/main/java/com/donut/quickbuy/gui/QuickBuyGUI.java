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
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.DecimalFormat;
import java.util.*;

public class QuickBuyGUI implements Listener {
    private final QuickBuyPlugin plugin;
    private final Set<UUID> editMode = new HashSet<>();
    private final Map<UUID, Map<Integer, String>> tempLayouts = new HashMap<>();
    private final Map<UUID, Integer> selectedSlotForAdd = new HashMap<>();
    private final Map<UUID, ShopItem> pendingItem = new HashMap<>();
    private final Map<UUID, Integer> pendingAmount = new HashMap<>();
    private final Set<UUID> awaitingSearchChat = new HashSet<>();
    private final Map<UUID, String> searchFilter = new HashMap<>();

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

    // 1. MAIN QUICK BUY MENU (6 Rows = 54 Slots)
    public void openMainMenu(Player player) {
        UUID uuid = player.getUniqueId();
        boolean isEditing = editMode.contains(uuid);
        Inventory inv = Bukkit.createInventory(null, 54, Component.text("Quick Buy"));

        Map<Integer, String> layout = isEditing
                ? tempLayouts.computeIfAbsent(uuid, k -> plugin.getDataManager().getPlayerLayout(uuid))
                : plugin.getDataManager().getPlayerLayout(uuid);

        // Slots 0-44: Quick Buy Slots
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
                    } else {
                        lore.add(color("&eClick to buy"));
                    }
                    meta.lore(lore);
                    stack.setItemMeta(meta);
                    inv.setItem(i, stack);
                }
            } else if (isEditing) {
                // Empty slot indicator in Edit Mode
                ItemStack glass = new ItemStack(Material.LIGHT_GRAY_STAINED_GLASS_PANE);
                ItemMeta meta = glass.getItemMeta();
                meta.displayName(color("&a+ Add Item"));
                meta.lore(List.of(color("&7Click to choose an item")));
                glass.setItemMeta(meta);
                inv.setItem(i, glass);
            }
        }

        // Bottom Bar (Slots 45-53)
        ItemStack filler = createButton(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 45; i < 54; i++) inv.setItem(i, filler);

        // Slot 53: Edit / Save Button (gaya sa screenshot)
        if (isEditing) {
            inv.setItem(53, createButton(Material.LIME_DYE, "&aEdit", List.of("&7Click to save changes")));
        } else {
            inv.setItem(53, createButton(Material.FEATHER, "&eEdit", List.of("&7Click to customize Quick Buy")));
        }

        player.openInventory(inv);
    }

    // 2. ITEM PICKER / SEARCH MENU
    public void openItemPicker(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, Component.text("Choose Item"));
        String filter = searchFilter.getOrDefault(player.getUniqueId(), "").toLowerCase();

        // Slot 0: Search Button
        inv.setItem(0, createButton(Material.OAK_SIGN, "&eSearch",
                List.of("&7Current: &f" + (filter.isEmpty() ? "None" : filter), "&aClick to type search in chat")));

        int slot = 1;
        for (ShopItem item : plugin.getDataManager().getCatalog()) {
            if (slot >= 45) break;
            if (!filter.isEmpty() && !item.id().toLowerCase().contains(filter)) continue;

            ItemStack stack = new ItemStack(item.material());
            ItemMeta meta = stack.getItemMeta();
            meta.displayName(color(item.displayName()));
            meta.lore(List.of(
                    color("&7Price: &a$" + formatPrice(item.price())),
                    color("&7Max per purchase: &f" + item.maxPerPurchase()),
                    color("&eClick to select")
            ));
            stack.setItemMeta(meta);
            inv.setItem(slot++, stack);
        }

        inv.setItem(49, createButton(Material.BARRIER, "&cCancel", List.of("&7Back to Quick Buy")));
        player.openInventory(inv);
    }

    // 3. HOW MANY TO BUY? (AMOUNT SELECTOR)
    public void openAmountMenu(Player player, ShopItem item, int currentAmount) {
        int clamped = Math.max(1, Math.min(item.maxPerPurchase(), currentAmount));
        pendingItem.put(player.getUniqueId(), item);
        pendingAmount.put(player.getUniqueId(), clamped);

        Inventory inv = Bukkit.createInventory(null, 27, Component.text("How many to buy?"));

        ItemStack preview = new ItemStack(item.material(), Math.min(64, clamped));
        ItemMeta meta = preview.getItemMeta();
        meta.displayName(color(item.displayName()));
        meta.lore(List.of(
                color("&7Max per purchase: &f" + item.maxPerPurchase()),
                color("&7Amount: &e" + clamped),
                color("&7Total Price: &a$" + formatPrice(item.price() * clamped))
        ));
        preview.setItemMeta(meta);
        inv.setItem(4, preview);

        inv.setItem(10, createButton(Material.RED_STAINED_GLASS_PANE, "&c-16", List.of()));
        inv.setItem(11, createButton(Material.RED_STAINED_GLASS_PANE, "&c-1", List.of()));
        inv.setItem(15, createButton(Material.LIME_STAINED_GLASS_PANE, "&a+1", List.of()));
        inv.setItem(16, createButton(Material.LIME_STAINED_GLASS_PANE, "&a+16", List.of()));

        inv.setItem(21, createButton(Material.BARRIER, "&cCancel", List.of()));
        inv.setItem(23, createButton(Material.EMERALD, "&aAdd to Quick Buy",
                List.of("&7Save to your Quick Buy slot")));

        player.openInventory(inv);
    }

    private ItemStack createButton(Material mat, String name, List<String> loreLines) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(color(name));
        List<Component> lore = new ArrayList<>();
        for (String line : loreLines) lore.add(color(line));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player player)) return;
        String title = LegacyComponentSerializer.legacySection().serialize(e.getView().title());
        UUID uuid = player.getUniqueId();

        // --- QUICK BUY MAIN MENU ---
        if (title.equals("Quick Buy")) {
            e.setCancelled(true);
            int slot = e.getRawSlot();
            if (slot < 0 || slot >= 54) return;

            boolean isEditing = editMode.contains(uuid);

            // Toggle Edit / Save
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

            if (slot < 45) {
                if (isEditing) {
                    Map<Integer, String> layout = tempLayouts.get(uuid);
                    if (layout.containsKey(slot)) {
                        // Click to remove
                        layout.remove(slot);
                        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.8f);
                        openMainMenu(player);
                    } else {
                        // Choose item to add
                        selectedSlotForAdd.put(uuid, slot);
                        searchFilter.remove(uuid);
                        openItemPicker(player);
                    }
                } else {
                    // Buy Mode
                    Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(uuid);
                    if (!layout.containsKey(slot)) return;
                    ShopItem shopItem = plugin.getDataManager().getItem(layout.get(slot));
                    if (shopItem == null) return;

                    Economy econ = plugin.getEconomy();
                    if (!econ.has(player, shopItem.price())) {
                        player.sendMessage(color("&cHindi sapat ang pera mo! Kailangan ng $" + formatPrice(shopItem.price())));
                        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                        return;
                    }

                    if (player.getInventory().firstEmpty() == -1) {
                        player.sendMessage(color("&cPuno na ang inventory mo!"));
                        return;
                    }

                    econ.withdrawPlayer(player, shopItem.price());
                    player.getInventory().addItem(new ItemStack(shopItem.material(), 1));
                    player.sendMessage(color("&aBumili ka ng " + shopItem.displayName() + " &asa halagang &e$" + formatPrice(shopItem.price())));
                    player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.5f);
                }
            }
        }

        // --- CHOOSE ITEM MENU ---
        else if (title.equals("Choose Item")) {
            e.setCancelled(true);
            int slot = e.getRawSlot();
            if (slot == 0) {
                awaitingSearchChat.add(uuid);
                player.closeInventory();
                player.sendMessage(color("&eI-type sa chat ang pangalan ng item na hahanapin mo (o 'clear'):"));
                return;
            }
            if (slot == 49) {
                openMainMenu(player);
                return;
            }
            ItemStack clicked = e.getCurrentItem();
            if (clicked != null && clicked.getType() != Material.AIR) {
                ShopItem chosen = plugin.getDataManager().getItem(clicked.getType().name());
                if (chosen != null) {
                    openAmountMenu(player, chosen, 1);
                }
            }
        }

        // --- HOW MANY TO BUY? MENU ---
        else if (title.equals("How many to buy?")) {
            e.setCancelled(true);
            ShopItem item = pendingItem.get(uuid);
            if (item == null) return;
            int amt = pendingAmount.getOrDefault(uuid, 1);

            switch (e.getRawSlot()) {
                case 10 -> openAmountMenu(player, item, amt - 16);
                case 11 -> openAmountMenu(player, item, amt - 1);
                case 15 -> openAmountMenu(player, item, amt + 1);
                case 16 -> openAmountMenu(player, item, amt + 16);
                case 21 -> openItemPicker(player);
                case 23 -> {
                    Integer targetSlot = selectedSlotForAdd.get(uuid);
                    if (targetSlot != null && tempLayouts.containsKey(uuid)) {
                        tempLayouts.get(uuid).put(targetSlot, item.id());
                    }
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.4f);
                    openMainMenu(player);
                }
            }
        }
    }

    @EventHandler
    public void onChatSearch(AsyncPlayerChatEvent e) {
        Player player = e.getPlayer();
        if (!awaitingSearchChat.remove(player.getUniqueId())) return;
        e.setCancelled(true);

        String msg = e.getMessage().trim();
        if (msg.equalsIgnoreCase("clear")) {
            searchFilter.remove(player.getUniqueId());
        } else {
            searchFilter.put(player.getUniqueId(), msg);
        }

        Bukkit.getScheduler().runTask(plugin, () -> openItemPicker(player));
    }
}

