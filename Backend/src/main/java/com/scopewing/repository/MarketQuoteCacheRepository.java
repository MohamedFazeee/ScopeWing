package com.scopewing.repository;

import com.scopewing.model.MarketQuoteCacheRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class MarketQuoteCacheRepository {

    private final JdbcTemplate jdbcTemplate;

    public MarketQuoteCacheRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<MarketQuoteCacheRecord> findBySymbol(String symbol) {
        List<MarketQuoteCacheRecord> rows = jdbcTemplate.query(
                """
                SELECT symbol, latest_price, previous_close, latest_volume, latest_trade_date,
                       source_url, fetched_at
                FROM market_quote_cache
                WHERE UPPER(symbol) = UPPER(?)
                LIMIT 1
                """,
                (rs, rowNum) -> {
                    Timestamp fetchedAt = rs.getTimestamp("fetched_at");
                    return new MarketQuoteCacheRecord(
                            rs.getString("symbol"),
                            rs.getBigDecimal("latest_price"),
                            rs.getBigDecimal("previous_close"),
                            rs.getLong("latest_volume"),
                            rs.getDate("latest_trade_date").toLocalDate(),
                            rs.getString("source_url"),
                            fetchedAt != null ? fetchedAt.toInstant() : null
                    );
                },
                symbol
        );
        return rows.stream().findFirst();
    }

    public void upsert(MarketQuoteCacheRecord record) {
        jdbcTemplate.update(
                """
                INSERT INTO market_quote_cache (
                    symbol, latest_price, previous_close, latest_volume, latest_trade_date, source_url
                )
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    latest_price = VALUES(latest_price),
                    previous_close = VALUES(previous_close),
                    latest_volume = VALUES(latest_volume),
                    latest_trade_date = VALUES(latest_trade_date),
                    source_url = VALUES(source_url),
                    fetched_at = CURRENT_TIMESTAMP
                """,
                record.symbol(),
                record.latestPrice(),
                record.previousClose(),
                record.latestVolume(),
                Date.valueOf(record.latestTradeDate()),
                record.sourceUrl()
        );
    }
}
