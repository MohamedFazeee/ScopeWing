package com.scopewing.dto;

import java.time.Instant;

public record ReportSummaryDto(String reportId, String symbol, Instant generatedAt, Integer score) {}
