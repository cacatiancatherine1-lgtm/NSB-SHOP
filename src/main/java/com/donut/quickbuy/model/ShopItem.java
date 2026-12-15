package com.donut.quickbuy.model;

import org.bukkit.Material;

public record ShopItem(String id, Material material, String displayName, double price, int maxPerPurchase) {
}

