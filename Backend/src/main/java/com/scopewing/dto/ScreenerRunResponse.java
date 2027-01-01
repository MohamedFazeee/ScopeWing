package com.scopewing.dto;

import java.util.List;

public record ScreenerRunResponse(List<ScreenerResultDto> results, boolean truncated, boolean livePricesAvailable) {}
