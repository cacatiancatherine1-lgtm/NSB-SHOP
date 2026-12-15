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

import java.util.*;

public class ItemDialogMenu {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private ItemDialogMenu() {
    }

    public static void open(QuickBuyPlugin plugin, Player player, int targetSlot, String filterQuery) {
        String normalizedFilter = filterQuery == null ? "" : filterQuery.trim().toLowerCase(Locale.ROOT);

        List<ShopItem> filteredItems = plugin.getDataManager().getCatalog().stream()
                .filter(item -> matchesSearch(item, normalizedFilter))
                .sorted(Comparator.comparing(item -> stripColors(item.getDisplayName()).toLowerCase(Locale.ROOT)))
                .toList();

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(
                Component.text(normalizedFilter.isEmpty()
                        ? "Showing " + filteredItems.size() + " allowed shop items. Type a keyword to search."
                        : "Search \"" + filterQuery.trim() + "\" (" + filteredItems.size() + " matches)")
                        .color(NamedTextColor.GRAY)
        ));

        for (ShopItem item : filteredItems) {
            ItemStack preview = new ItemStack(item.getMaterial(), 1);
            body.add(DialogBody.item(
                    preview,
                    Component.text()
                            .append(LEGACY.deserialize(item.getDisplayName()).decoration(TextDecoration.ITALIC, false))
                            .append(Component.text(" ($" + (int) item.getPrice() + ", max " + item.getMaxPerPurchase() + ")")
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
                        .initial(filterQuery == null ? "" : filterQuery.trim())
                        .maxLength(32)
                        .build()
        );

        List<ActionButton> actions = new ArrayList<>();

        // Search button that re-opens the dialog with the entered search text
        actions.add(ActionButton.create(
                Component.text("Search").color(NamedTextColor.YELLOW),
                Component.text("Filter items by name").color(NamedTextColor.GRAY),
                120,
                DialogAction.customClick((DialogResponseView view, net.kyori.adventure.audience.Audience audience) -> {
                    if (!(audience instanceof Player targetPlayer)) return;
                    String query = view.getText("search");
                    plugin.getServer().getScheduler().runTask(plugin, () ->
                            open(plugin, targetPlayer, targetSlot, query == null ? "" : query)
                    );
                }, ClickCallback.Options.builder().uses(1).build())
        ));

        // Item selection buttons
        for (ShopItem item : filteredItems) {
            String cleanName = stripColors(item.getDisplayName());
            actions.add(ActionButton.create(
                    LEGACY.deserialize(item.getDisplayName()).decoration(TextDecoration.ITALIC, false),
                    Component.text("Assign " + cleanName + " ($" + (int) item.getPrice() + ") to slot " + targetSlot)
                            .color(NamedTextColor.GRAY),
                    150,
                    DialogAction.customClick((DialogResponseView view, net.kyori.adventure.audience.Audience audience) -> {
                        if (!(audience instanceof Player targetPlayer)) return;
                        plugin.getServer().getScheduler().runTask(plugin, () -> {
                            Map<Integer, String> layout = plugin.getDataManager().getPlayerLayout(targetPlayer.getUniqueId());
                            layout.put(targetSlot, item.getId());
                            plugin.getDataManager().setPlayerLayout(targetPlayer.getUniqueId(), layout);

                            targetPlayer.sendMessage(LEGACY.deserialize(
                                    "&aAssigned " + item.getDisplayName() + " &ato Quick Buy slot &e" + targetSlot + "&a."
                            ));
                            QuickBuyGUI.open(plugin, targetPlayer, true);
                        });
                    }, ClickCallback.Options.builder().uses(1).build())
            ));
        }

        // Cancel button that returns to Quick Buy edit GUI
        actions.add(ActionButton.create(
                Component.text("Cancel").color(NamedTextColor.RED),
                Component.text("Return to Quick Buy").color(NamedTextColor.GRAY),
                120,
                DialogAction.customClick((DialogResponseView view, net.kyori.adventure.audience.Audience audience) -> {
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

    private static boolean matchesSearch(ShopItem item, String query) {
        if (query.isEmpty()) return true;
        String display = stripColors(item.getDisplayName()).toLowerCase(Locale.ROOT);
        String materialName = item.getMaterial().name().replace('_', ' ').toLowerCase(Locale.ROOT);
        String id = item.getId().replace('_', ' ').toLowerCase(Locale.ROOT);
        return display.contains(query) || materialName.contains(query) || id.contains(query);
    }

    private static String stripColors(String input) {
        if (input == null) return "";
        return input.replaceAll("(?i)&[0-9A-FK-ORX]", "")
                .replaceAll("(?i)&#[0-9A-F]{6}", "");
    }
}
