-- ScopeWing MySQL 8 schema. Safe to re-run.
CREATE TABLE IF NOT EXISTS users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    phone_number VARCHAR(32) NULL,
    city VARCHAR(100) NULL,
    state VARCHAR(100) NULL,
    address VARCHAR(500) NULL,
    occupation VARCHAR(100) NULL,
    preferred_max_price DECIMAL(14, 2) NULL,
    preferred_min_market_cap_cr DECIMAL(16, 2) NULL,
    preferred_max_pe_ratio DECIMAL(10, 2) NULL,
    preferred_min_daily_volume BIGINT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS companies (
    symbol VARCHAR(32) NOT NULL,
    cin VARCHAR(21) NULL,
    name VARCHAR(200) NOT NULL,
    exchange VARCHAR(16) NOT NULL,
    status VARCHAR(32) NOT NULL,
    is_synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    source_name VARCHAR(100) NOT NULL DEFAULT 'UNKNOWN',
    source_url VARCHAR(500) NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol),
    UNIQUE KEY uk_company_cin (cin),
    KEY idx_company_name (name),
    KEY idx_company_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS market_data (
    symbol VARCHAR(32) NOT NULL,
    trade_date DATE NOT NULL,
    open DECIMAL(14, 4) NOT NULL,
    high DECIMAL(14, 4) NOT NULL,
    low DECIMAL(14, 4) NOT NULL,
    close DECIMAL(14, 4) NOT NULL,
    volume BIGINT NOT NULL,
    is_synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    source_name VARCHAR(100) NOT NULL DEFAULT 'UNKNOWN',
    source_url VARCHAR(500) NULL,
    imported_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol, trade_date),
    KEY idx_price_trade_date (trade_date),
    CONSTRAINT fk_market_company FOREIGN KEY (symbol) REFERENCES companies(symbol) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS market_quote_cache (
    symbol VARCHAR(32) NOT NULL,
    latest_price DECIMAL(14, 4) NOT NULL,
    previous_close DECIMAL(14, 4) NULL,
    latest_volume BIGINT NOT NULL DEFAULT 0,
    latest_trade_date DATE NOT NULL,
    source_url VARCHAR(500) NULL,
    fetched_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol),
    CONSTRAINT fk_market_quote_cache_company FOREIGN KEY (symbol) REFERENCES companies(symbol) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS news_alerts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    symbol VARCHAR(32) NOT NULL,
    published_at DATETIME NOT NULL,
    title VARCHAR(500) NOT NULL,
    url VARCHAR(1000) NOT NULL,
    url_hash CHAR(64) NOT NULL,
    source_name VARCHAR(100) NOT NULL DEFAULT 'UNKNOWN',
    is_synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    fetched_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_announcement_dedupe (symbol, url_hash),
    KEY idx_announcement_symbol_date (symbol, published_at),
    CONSTRAINT fk_news_company FOREIGN KEY (symbol) REFERENCES companies(symbol) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS company_fundamentals (
    symbol VARCHAR(32) NOT NULL,
    period_label VARCHAR(40) NOT NULL,
    market_cap_cr DECIMAL(16, 2) NULL,
    pe_ratio DECIMAL(10, 2) NULL,
    pb_ratio DECIMAL(10, 2) NULL,
    debt_to_equity DECIMAL(10, 2) NULL,
    roe_pct DECIMAL(10, 2) NULL,
    revenue_growth_yoy_pct DECIMAL(10, 2) NULL,
    net_margin_pct DECIMAL(10, 2) NULL,
    source_name VARCHAR(100) NOT NULL DEFAULT 'UNKNOWN',
    source_url VARCHAR(500) NULL,
    is_synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    fetched_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol, period_label),
    CONSTRAINT fk_fundamentals_company FOREIGN KEY (symbol) REFERENCES companies(symbol) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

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

CREATE TABLE IF NOT EXISTS audit_reports (
    id CHAR(36) NOT NULL,
    symbol VARCHAR(32) NULL,
    owner_email VARCHAR(254) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    score INT NULL,
    report_json JSON NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_report_symbol_date (symbol, created_at),
    KEY idx_audit_report_owner_date (owner_email, created_at),
    CONSTRAINT fk_audit_report_owner FOREIGN KEY (owner_email) REFERENCES users(email) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS watchlist_items (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_watchlist_user_symbol (user_id, symbol),
    KEY idx_watchlist_symbol (symbol),
    CONSTRAINT fk_watchlist_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_watchlist_company FOREIGN KEY (symbol) REFERENCES companies(symbol) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
