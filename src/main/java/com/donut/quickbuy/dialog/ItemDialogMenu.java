package com.donut.quickbuy.dialog;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.gui.QuickBuyGUI;
import com.donut.quickbuy.model.ShopItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.audience.Audience;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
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
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ItemDialogMenu implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final Map<UUID, SearchSession> PENDING_SEARCH = new ConcurrentHashMap<>();
    private static final int ITEMS_PER_PAGE = 45;

    private final QuickBuyPlugin plugin;
    private final NamespacedKey actionKey;
    private final NamespacedKey itemIdKey;

    public ItemDialogMenu(QuickBuyPlugin plugin) {
        this.plugin = plugin;
        this.actionKey = new NamespacedKey(plugin, "picker_action");
        this.itemIdKey = new NamespacedKey(plugin, "picker_item_id");
    }

    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, String filterQuery) {
        open(plugin, player, targetSlot, filterQuery, 0);
    }

    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, String filterQuery, int page) {
        String cleanFilter = filterQuery == null ? "" : filterQuery.trim();
        String normalizedFilter = cleanFilter.toLowerCase(Locale.ROOT);

        List<ShopItem> filteredItems = extractCatalog(plugin).stream()
                .filter(item -> matchesSearch(item, normalizedFilter))
                .sorted(Comparator.comparing(item -> stripColors(getItemDisplayName(item)).toLowerCase(Locale.ROOT)))
                .toList();

        if (tryShowDialog(plugin, player, targetSlot, cleanFilter, filteredItems)) {
            return;
        }

        openChestFallback(plugin, player, targetSlot, cleanFilter, normalizedFilter, filteredItems, page);
    }

    private static boolean tryShowDialog(QuickBuyPlugin plugin, Player player, int targetSlot,
                                         String cleanFilter, List<ShopItem> filteredItems) {
        try {
            List<DialogBody> body = new ArrayList<>();
            for (ShopItem item : filteredItems) {
                body.add(DialogBody.item(
                        new ItemStack(getItemMaterial(item), 1),
                        LEGACY.deserialize(getItemDisplayName(item))
                                .decoration(TextDecoration.ITALIC, false),
                        true, false, 16, 16
                ));
            }

            DialogInput searchInput = DialogInput.text(
                    "search", Component.text("Search").color(NamedTextColor.WHITE)
            ).initial(cleanFilter).maxLength(32).build();

            ClickCallback.Options callbackOptions = ClickCallback.Options.builder()
                    .uses(1)
                    .build();

            ActionButton searchButton = ActionButton.create(
                    Component.text("Search").color(NamedTextColor.WHITE),
                    Component.text("Filter items").color(NamedTextColor.GRAY),
                    110,
                    DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                        if (!(audience instanceof Player targetPlayer)) return;
                        String query = view.getText("search");
                        plugin.getServer().getScheduler().runTask(plugin, () ->
                                open(plugin, targetPlayer, targetSlot, query == null ? "" : query));
                    }, callbackOptions)
            );

            List<ActionButton> actions = new ArrayList<>();
            actions.add(searchButton);

            for (ShopItem item : filteredItems) {
                String displayName = getItemDisplayName(item);
                String cleanName = stripColors(displayName);
                double price = getItemPrice(item);

                actions.add(ActionButton.create(
                        LEGACY.deserialize(displayName).decoration(TextDecoration.ITALIC, false),
                        Component.text(cleanName + " - $" + formatMoney(price))
                                .color(NamedTextColor.GRAY),
                        145,
                        DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                            if (!(audience instanceof Player targetPlayer)) return;
                            plugin.getServer().getScheduler().runTask(plugin, () ->
                                    QuantityDialogMenu.open(plugin, targetPlayer, targetSlot, item, true));
                        }, callbackOptions)
                ));
            }

            ActionButton cancelButton = ActionButton.create(
                    Component.text("Cancel").color(NamedTextColor.RED),
                    Component.text("Back to Quick Buy").color(NamedTextColor.GRAY),
                    140,
                    DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                        if (!(audience instanceof Player targetPlayer)) return;
                        plugin.getServer().getScheduler().runTask(plugin, () ->
                                QuickBuyGUI.open(plugin, targetPlayer, true));
                    }, callbackOptions)
            );

            DialogBase base = DialogBase.builder(
                            Component.text("Choose Item").color(NamedTextColor.WHITE))
                    .canCloseWithEscape(true)
                    .pause(false)
                    .body(body)
                    .inputs(List.of(searchInput))
                    .build();

            Dialog dialog = Dialog.create(builder -> builder.empty()
                    .base(base)
                    .type(DialogType.multiAction(actions, cancelButton, 4))
            );

            player.showDialog(dialog);
            return true;
        } catch (Throwable error) {
            plugin.getLogger().warning("Could not open item dialog; using inventory fallback: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage());
            return false;
        }
    }

    private static void openChestFallback(QuickBuyPlugin plugin, Player player, int targetSlot,
                                          String cleanFilter, String normalizedFilter,
                                          List<ShopItem> filteredItems, int page) {
        int totalPages = Math.max(1, (int) Math.ceil((double) filteredItems.size() / ITEMS_PER_PAGE));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));

        PickerHolder holder = new PickerHolder(targetSlot, cleanFilter, safePage);
        String titleText = cleanFilter.isEmpty()
                ? "&8Choose Item &7(" + (safePage + 1) + "/" + totalPages + ")"
                : "&8Search: &f" + cleanFilter;
        Inventory inv = Bukkit.createInventory(holder, 54,
                LEGACY.deserialize(titleText).decoration(TextDecoration.ITALIC, false));
        holder.setInventory(inv);

        NamespacedKey actKey = new NamespacedKey(plugin, "picker_action");
        NamespacedKey idKey = new NamespacedKey(plugin, "picker_item_id");

        int startIndex = safePage * ITEMS_PER_PAGE;
        int endIndex = Math.min(startIndex + ITEMS_PER_PAGE, filteredItems.size());

        for (int i = startIndex; i < endIndex; i++) {
            int guiSlot = i - startIndex;
            ShopItem shopItem = filteredItems.get(i);
            Material mat = getItemMaterial(shopItem);
            String displayName = getItemDisplayName(shopItem);
            double price = getItemPrice(shopItem);
            int maxPurchase = getItemMaxPurchase(shopItem);
            String itemId = getItemId(shopItem);

            ItemStack icon = new ItemStack(mat, 1);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.displayName(LEGACY.deserialize(displayName).decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(
                        LEGACY.deserialize("&7Price: &a$" + formatMoney(price)).decoration(TextDecoration.ITALIC, false),
                        LEGACY.deserialize("&7Max per purchase: &f" + maxPurchase).decoration(TextDecoration.ITALIC, false),
                        Component.empty(),
                        LEGACY.deserialize("&eClick &7to select amount").decoration(TextDecoration.ITALIC, false)
                ));
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
                meta.getPersistentDataContainer().set(actKey, PersistentDataType.STRING, "SELECT_ITEM");
                meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, itemId);
                icon.setItemMeta(meta);
            }
            inv.setItem(guiSlot, icon);
        }

        ItemStack filler = createPane(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int slot = 45; slot < 54; slot++) {
            inv.setItem(slot, filler);
        }

        if (safePage > 0) {
            inv.setItem(45, createButton(Material.ARROW, "&ePrevious Page",
                    List.of("&7Go to page &f" + safePage), actKey, "PREV_PAGE"));
        }

        inv.setItem(48, createButton(Material.OAK_SIGN, "&eSearch",
                List.of(
                        normalizedFilter.isEmpty() ? "&7Current filter: &fNone" : "&7Current filter: &f" + cleanFilter,
                        "&aClick &7to type a search keyword"
                ), actKey, "SEARCH"));

        inv.setItem(49, createButton(Material.RED_STAINED_GLASS_PANE, "&cCancel",
                List.of("&7Return to Quick Buy"), actKey, "CANCEL"));

        if (!normalizedFilter.isEmpty()) {
            inv.setItem(50, createButton(Material.BARRIER, "&6Clear Search",
                    List.of("&7Show all allowed items"), actKey, "CLEAR_SEARCH"));
        }

        if (safePage + 1 < totalPages) {
            inv.setItem(53, createButton(Material.ARROW, "&eNext Page",
                    List.of("&7Go to page &f" + (safePage + 2)), actKey, "NEXT_PAGE"));
        }

        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory().getHolder() instanceof PickerHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getInventory()) {
            return;
        }

        ItemStack current = event.getCurrentItem();
        if (current == null || !current.hasItemMeta()) return;
        ItemMeta meta = current.getItemMeta();
        String action = meta.getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        if (action == null) return;

        switch (action) {
            case "CANCEL" -> QuickBuyGUI.open(plugin, player, true);
            case "PREV_PAGE" -> open(plugin, player, holder.targetSlot, holder.filterQuery, holder.page - 1);
            case "NEXT_PAGE" -> open(plugin, player, holder.targetSlot, holder.filterQuery, holder.page + 1);
            case "CLEAR_SEARCH" -> open(plugin, player, holder.targetSlot, "", 0);
            case "SEARCH" -> {
                player.closeInventory();
                PENDING_SEARCH.put(player.getUniqueId(), new SearchSession(holder.targetSlot));
                player.sendMessage(LEGACY.deserialize("&eType the item name to search in chat, or type &ccancel&e:"));
            }
            case "SELECT_ITEM" -> {
                String itemId = meta.getPersistentDataContainer().get(itemIdKey, PersistentDataType.STRING);
                if (itemId == null) return;
                ShopItem shopItem = findItemById(plugin, itemId);
                if (shopItem == null) return;

                QuantityDialogMenu.open(plugin, player, holder.targetSlot, shopItem, true);
            }
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        SearchSession session = PENDING_SEARCH.remove(player.getUniqueId());
        if (session == null) return;

        event.setCancelled(true);
        String msg = event.getMessage().trim();

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (msg.equalsIgnoreCase("cancel")) {
                open(plugin, player, session.targetSlot, "", 0);
            } else {
                open(plugin, player, session.targetSlot, msg, 0);
            }
        });
    }

    private static ShopItem findItemById(QuickBuyPlugin plugin, String itemId) {
        for (ShopItem item : extractCatalog(plugin)) {
            if (getItemId(item).equalsIgnoreCase(itemId)) {
                return item;
            }
        }
        return null;
    }

    private static List<ShopItem> extractCatalog(QuickBuyPlugin plugin) {
        List<ShopItem> result = new ArrayList<>();
        if (plugin == null || plugin.getDataManager() == null) return result;
        Object raw = invokeOrField(plugin.getDataManager(), List.of("getCatalog", "getItems", "getShopItems", "catalog", "items"), null);
        if (raw instanceof Iterable<?> iterable) {
            for (Object obj : iterable) {
                if (obj instanceof ShopItem shopItem) {
                    result.add(shopItem);
                }
            }
        }
        return result;
    }

    private static boolean matchesSearch(ShopItem item, String query) {
        if (query.isEmpty()) return true;
        String display = stripColors(getItemDisplayName(item)).toLowerCase(Locale.ROOT);
        String matName = getItemMaterial(item).name().replace('_', ' ').toLowerCase(Locale.ROOT);
        String id = getItemId(item).replace('_', ' ').toLowerCase(Locale.ROOT);
        return display.contains(query) || matName.contains(query) || id.contains(query);
    }

    private static String stripColors(String input) {
        if (input == null) return "";
        return input.replaceAll("(?i)&[0-9A-FK-ORX]", "")
                .replaceAll("(?i)&#[0-9A-F]{6}", "");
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

    private static String getItemId(ShopItem item) {
        Object val = invokeOrField(item, List.of("getId", "getItemId", "id", "itemId"), getItemMaterial(item).name());
        return String.valueOf(val);
    }

    private static String getItemDisplayName(ShopItem item) {
        Object val = invokeOrField(item, List.of("getDisplayName", "getName", "displayName", "name"), getItemMaterial(item).name());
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

    private record SearchSession(int targetSlot) {
    }

    public static class PickerHolder implements InventoryHolder {
        private final int targetSlot;
        private final String filterQuery;
        private final int page;
        private Inventory inventory;

        public PickerHolder(int targetSlot, String filterQuery, int page) {
            this.targetSlot = targetSlot;
            this.filterQuery = filterQuery;
            this.page = page;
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