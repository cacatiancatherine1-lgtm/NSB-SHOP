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
import java.util.List;
import java.util.Map;

public final class QuantityDialogMenu {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private QuantityDialogMenu() {
    }

    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, ShopItem item, boolean forQuickBuySetup) {
        int maxPurchase = Math.max(1, getItemMaxPurchase(item));
        Material mat = getItemMaterial(item);
        String displayName = getItemDisplayName(item);
        String itemId = getItemId(item);
        double unitPrice = getItemPrice(item);

        List<DialogBody> body = List.of(
                DialogBody.item(
                        new ItemStack(mat, 1),
                        LEGACY.deserialize(displayName).decoration(TextDecoration.ITALIC, false),
                        false,
                        false,
                        16,
                        16
                ),
                DialogBody.plainMessage(
                        Component.text("Max per purchase: ").color(NamedTextColor.GRAY)
                                .append(Component.text(String.valueOf(maxPurchase)).color(NamedTextColor.WHITE))
                )
        );

        List<DialogInput> inputs = List.of(
                DialogInput.text("amount", Component.text("Amount").color(NamedTextColor.WHITE))
                        .initial("1")
                        .maxLength(4)
                        .build()
        );

        ActionButton cancelButton = ActionButton.create(
                Component.text("Cancel").color(NamedTextColor.RED),
                Component.text("Cancel and go back").color(NamedTextColor.GRAY),
                130,
                DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                    if (!(audience instanceof Player targetPlayer)) return;
                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        if (forQuickBuySetup) {
                            ItemDialogMenu.open(plugin, targetPlayer, targetSlot, "");
                        } else {
                            QuickBuyGUI.open(plugin, targetPlayer, false);
                        }
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        String confirmLabel = forQuickBuySetup ? "Add to Quick Buy" : "Buy";
        NamedTextColor confirmColor = forQuickBuySetup ? NamedTextColor.WHITE : NamedTextColor.GREEN;

        ActionButton confirmButton = ActionButton.create(
                Component.text(confirmLabel).color(confirmColor),
                Component.text(forQuickBuySetup
                        ? "Save item and amount to Quick Buy"
                        : "Confirm purchase").color(NamedTextColor.GRAY),
                130,
                DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                    if (!(audience instanceof Player targetPlayer)) return;
                    String rawAmount = view.getText("amount");

                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        int parsedAmount = parseAndClampAmount(rawAmount, maxPurchase);
                        if (parsedAmount <= 0) {
                            targetPlayer.sendMessage(LEGACY.deserialize("&cPlease enter a valid number."));
                            open(plugin, targetPlayer, targetSlot, item, forQuickBuySetup);
                            return;
                        }

                        if (forQuickBuySetup) {
                            Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(targetPlayer.getUniqueId());
                            layout.put(targetSlot, itemId + ":" + parsedAmount);
                            plugin.getDataManager().setPlayerLayout(targetPlayer.getUniqueId(), layout);

                            targetPlayer.sendMessage(LEGACY.deserialize(
                                    "&aAdded &e" + parsedAmount + "x " + displayName + " &ato Quick Buy!"
                            ));
                            QuickBuyGUI.open(plugin, targetPlayer, true);
                        } else {
                            executePurchase(plugin, targetPlayer, mat, displayName, unitPrice, parsedAmount);
                            QuickBuyGUI.open(plugin, targetPlayer, false);
                        }
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        DialogBase base = DialogBase.builder(Component.text("How many to buy?").color(NamedTextColor.WHITE))
                .canCloseWithEscape(true)
                .pause(false)
                .body(body)
                .inputs(inputs)
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(base)
                .type(DialogType.confirmation(confirmButton, cancelButton))
        );

        player.showDialog(dialog);
    }

    private static int parseAndClampAmount(String raw, int maxPurchase) {
        if (raw == null || raw.trim().isEmpty()) return 1;
        try {
            int val = Integer.parseInt(raw.trim());
            if (val < 1) return -1;
            return Math.min(val, maxPurchase);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private static void executePurchase(QuickBuyPlugin plugin, Player player, Material mat,
                                        String displayName, double unitPrice, int amount) {
        double totalCost = unitPrice * amount;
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

        ItemStack stack = new ItemStack(mat, amount);
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        if (!leftover.isEmpty() && plugin.getConfig().getBoolean("SETTINGS.DROP-ITEMS-IF-FULL", true)) {
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }

        player.sendMessage(LEGACY.deserialize(
                "&aPurchased &e" + amount + "x " + displayName + " &afor &e$" + formatMoney(totalCost) + "&a!"
        ));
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
}
