package com.scopewing.model;

public enum VerificationStatus {
    VERIFIED_LISTED("Verified Listed"),
    EXCHANGE_LISTING_MATCH("Exchange Listing Match"),
    UNLISTED("Unlisted"),
    LOOKALIKE_ALERT("Lookalike Alert"),
    NOT_FOUND("Not Found");

    private final String label;

    VerificationStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
