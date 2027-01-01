package com.scopewing.dto;

import java.time.Instant;

public record SavedScreenDto(long id, String name, String queryText, Instant createdAt) {}
