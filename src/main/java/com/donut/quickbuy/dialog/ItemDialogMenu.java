package com.donut.quickbuy.dialog;

import com.donut.quickbuy.QuickBuyPlugin;
import com.donut.quickbuy.gui.QuickBuyGUI;
import com.donut.quickbuy.model.ShopItem;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

public final class ItemDialogMenu {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private ItemDialogMenu() {
    }

    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, String filterQuery) {
        String cleanFilter = filterQuery == null ? "" : filterQuery.trim();
        String normalizedFilter = cleanFilter.toLowerCase(Locale.ROOT);

        List<ShopItem> filteredItems = extractCatalog(plugin).stream()
                .filter(item -> matchesSearch(item, normalizedFilter))
                .sorted(Comparator.comparing(item -> stripColors(getItemDisplayName(item)).toLowerCase(Locale.ROOT)))
                .toList();

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(
                Component.text(cleanFilter.isEmpty()
                        ? "Choose an item (" + filteredItems.size() + " available)"
                        : "Search: \"" + cleanFilter + "\" (" + filteredItems.size() + " found)")
                        .color(NamedTextColor.GRAY)
        ));

        for (ShopItem item : filteredItems) {
            Material mat = getItemMaterial(item);
            String name = getItemDisplayName(item);
            double price = getItemPrice(item);
            int maxPurchase = getItemMaxPurchase(item);

            body.add(DialogBody.item(
                    new ItemStack(mat, 1),
                    Component.text()
                            .append(LEGACY.deserialize(name).decoration(TextDecoration.ITALIC, false))
                            .append(Component.text(" - $" + formatMoney(price) + " (Max: " + maxPurchase + ")")
                                    .color(NamedTextColor.GREEN))
                            .build(),
                    true,
                    false,
                    16,
                    16
            ));
        }

        List<DialogInput> inputs = List.of(
                DialogInput.text("search", Component.text("Search").color(NamedTextColor.WHITE))
                        .initial(cleanFilter)
                        .maxLength(32)
                        .build()
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.create(
                Component.text("Search").color(NamedTextColor.YELLOW),
                Component.text("Filter items").color(NamedTextColor.GRAY),
                120,
                DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                    if (!(audience instanceof Player targetPlayer)) return;
                    String query = view.getText("search");
                    plugin.getServer().getScheduler().runTask(plugin, () ->
                            open(plugin, targetPlayer, targetSlot, query == null ? "" : query)
                    );
                }, ClickCallback.Options.builder().uses(1).build())
        ));

        for (ShopItem item : filteredItems) {
            String displayName = getItemDisplayName(item);
            String cleanName = stripColors(displayName);
            double price = getItemPrice(item);

            actions.add(ActionButton.create(
                    LEGACY.deserialize(displayName).decoration(TextDecoration.ITALIC, false),
                    Component.text(cleanName + " - $" + formatMoney(price)).color(NamedTextColor.GRAY),
                    150,
                    DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                        if (!(audience instanceof Player targetPlayer)) return;
                        plugin.getServer().getScheduler().runTask(plugin, () ->
                                QuantityDialogMenu.open(plugin, targetPlayer, targetSlot, item, true)
                        );
                    }, ClickCallback.Options.builder().uses(1).build())
            ));
        }

        actions.add(ActionButton.create(
                Component.text("Cancel").color(NamedTextColor.RED),
                Component.text("Back to Quick Buy").color(NamedTextColor.GRAY),
                120,
                DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                    if (!(audience instanceof Player targetPlayer)) return;
                    plugin.getServer().getScheduler().runTask(plugin, () ->
                            QuickBuyGUI.open(plugin, targetPlayer, true)
                    );
                }, ClickCallback.Options.builder().uses(1).build())
        ));

        DialogBase base = DialogBase.builder(Component.text("Choose Item").color(NamedTextColor.WHITE))
                .canCloseWithEscape(true)
                .pause(false)
                .body(body)
                .inputs(inputs)
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(base)
                .type(DialogType.multiAction(actions, null, 4))
        );

        player.showDialog(dialog);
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

    private static String formatMoney(double amount) {
        if (amount == (long) amount) {
            return String.format("%d", (long) amount);
        }
        return String.format("%.2f", amount);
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
                                             }
