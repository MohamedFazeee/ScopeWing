ALTER TABLE users
    ADD COLUMN preferred_max_price DECIMAL(14, 2) NULL,
    ADD COLUMN preferred_min_market_cap_cr DECIMAL(16, 2) NULL,
    ADD COLUMN preferred_max_pe_ratio DECIMAL(10, 2) NULL,
    ADD COLUMN preferred_min_daily_volume BIGINT NULL;
