package com.scopewing.model;

public enum NewsTag {
    OFFICIAL("Official"),
    UNVERIFIED("Unverified"),
    PROMOTIONAL_HYPE("Promotional Hype");

    private final String label;

    NewsTag(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
