package com.scopewing.model;

public enum SpikeClassification {
    EXPECTED_NEWS_BACKED("Expected (News-Backed)"),
    SUSPICIOUS_NO_ANNOUNCEMENT("Suspicious (No Official Announcement Found)"),
    UNCHECKED("Unchecked");

    private final String label;

    SpikeClassification(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
