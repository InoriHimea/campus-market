package com.campus.market.domain;

public enum ItemCondition {
    NEW("全新"), LIKE_NEW("九成新"), GOOD("八成新"), FAIR("有使用痕迹");

    private final String label;

    ItemCondition(String label) { this.label = label; }

    public String getLabel() { return label; }
}
