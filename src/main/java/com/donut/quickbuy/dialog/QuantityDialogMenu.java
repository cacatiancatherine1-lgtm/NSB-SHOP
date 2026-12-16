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
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

public class QuantityDialogMenu {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private QuantityDialogMenu() {
    }

    /**
     * Opens the "How many to buy?" dialog either for assigning a slot in Edit Mode
     * ("Add to Quick Buy") or for purchasing directly in Normal Mode ("Buy").
     */
    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, ShopItem item, boolean forQuickBuySetup) {
        int maxPurchase = Math.max(1, item.getMaxPerPurchase());

        List<DialogBody> body = List.of(
                DialogBody.item(
                        new ItemStack(item.getMaterial(), 1),
                        LEGACY.deserialize(item.getDisplayName()).decoration(TextDecoration.ITALIC, false),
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
                Component.text("Return without saving").color(NamedTextColor.GRAY),
                130,
                DialogAction.customClick((DialogResponseView view, net.kyori.adventure.audience.Audience audience) -> {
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
                        ? "Save item and default amount to Quick Buy"
                        : "Confirm purchase").color(NamedTextColor.GRAY),
                130,
                DialogAction.customClick((DialogResponseView view, net.kyori.adventure.audience.Audience audience) -> {
                    if (!(audience instanceof Player targetPlayer)) return;
                    String rawAmount = view.getText("amount");

                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        int parsedAmount = parseAndClampAmount(rawAmount, maxPurchase);
                        if (parsedAmount <= 0) {
                            targetPlayer.sendMessage(LEGACY.deserialize("&cPlease enter a valid positive number."));
                            open(plugin, targetPlayer, targetSlot, item, forQuickBuySetup);
                            return;
                        }

                        if (forQuickBuySetup) {
                            Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(targetPlayer.getUniqueId());
                            layout.put(targetSlot, item.getId() + ":" + parsedAmount);
                            plugin.getDataManager().setPlayerLayout(targetPlayer.getUniqueId(), layout);

                            targetPlayer.sendMessage(LEGACY.deserialize(
                                    "&aAdded &e" + parsedAmount + "x " + item.getDisplayName() + " &ato Quick Buy!"
                            ));
                            QuickBuyGUI.open(plugin, targetPlayer, true);
                        } else {
                            handlePurchase(plugin, targetPlayer, item, parsedAmount);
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
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void handlePurchase(QuickBuyPlugin plugin, Player player, ShopItem item, int amount) {
        double totalCost = item.getPrice() * amount;
        double balance = plugin.getEconomyManager().getBalance(player);

        if (balance < totalCost) {
            player.sendMessage(LEGACY.deserialize(
                    "&cInsufficient balance! Needed: &e$" + String.format("%.2f", totalCost)
            ));
            return;
        }

        if (!plugin.getEconomyManager().withdraw(player, totalCost)) {
            player.sendMessage(LEGACY.deserialize("&cTransaction failed. Please try again."));
            return;
        }

        ItemStack purchased = new ItemStack(item.getMaterial(), amount);
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(purchased);
        if (!leftover.isEmpty() && plugin.getConfig().getBoolean("SETTINGS.DROP-ITEMS-IF-FULL", true)) {
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }

        player.sendMessage(LEGACY.deserialize(
                "&aPurchased &e" + amount + "x " + item.getDisplayName() + " &afor &e$" + String.format("%.2f", totalCost) + "&a!"
        ));
    }
}
