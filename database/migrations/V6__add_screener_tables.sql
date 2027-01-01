CREATE TABLE IF NOT EXISTS stock_fundamentals (
    symbol VARCHAR(32) NOT NULL,
    company_name VARCHAR(200) NOT NULL,
    sector VARCHAR(120) NULL,
    market_cap_cr DECIMAL(16, 2) NULL,
    pe_ratio DECIMAL(10, 2) NULL,
    pb_ratio DECIMAL(10, 2) NULL,
    roe DECIMAL(10, 2) NULL,
    roce DECIMAL(10, 2) NULL,
    debt_to_equity DECIMAL(10, 2) NULL,
    dividend_yield DECIMAL(10, 2) NULL,
    promoter_holding DECIMAL(10, 2) NULL,
    promoter_pledging DECIMAL(10, 2) NULL,
    profit_growth_3y DECIMAL(10, 2) NULL,
    sales_growth_3y DECIMAL(10, 2) NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol),
    KEY idx_stock_fundamentals_sector (sector),
    KEY idx_stock_fundamentals_market_cap (market_cap_cr),
    KEY idx_stock_fundamentals_pe (pe_ratio)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS saved_screens (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    query_text VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_saved_screens_user_created (user_id, created_at),
    CONSTRAINT fk_saved_screens_user FOREIGN KEY (user_id)
        REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
