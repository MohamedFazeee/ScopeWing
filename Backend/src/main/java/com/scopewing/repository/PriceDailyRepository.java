package com.scopewing.repository;

import com.scopewing.model.PriceDailyRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class PriceDailyRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<PriceDailyRecord> ROW_MAPPER = (rs, rowNum) -> new PriceDailyRecord(
            rs.getString("symbol"),
            rs.getDate("trade_date").toLocalDate(),
            rs.getBigDecimal("open"),
            rs.getBigDecimal("high"),
            rs.getBigDecimal("low"),
            rs.getBigDecimal("close"),
            rs.getLong("volume"),
            rs.getBoolean("is_synthetic"),
            rs.getString("source_name"),
            rs.getString("source_url")
    );

    public PriceDailyRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<PriceDailyRecord> findBySymbolOrderByDateAsc(String symbol) {
        return jdbcTemplate.query(
                """
                SELECT symbol, trade_date, open, high, low, close, volume, is_synthetic, source_name, source_url
                FROM market_data
                WHERE UPPER(symbol) = UPPER(?)
                ORDER BY trade_date ASC
                """,
                ROW_MAPPER,
                symbol
        );
    }

    public Optional<Instant> findLatestImportedAt(String symbol) {
        List<Timestamp> values = jdbcTemplate.query(
                "SELECT MAX(imported_at) FROM market_data WHERE UPPER(symbol) = UPPER(?)",
                (rs, rowNum) -> rs.getTimestamp(1),
                symbol
        );
        return values.stream().filter(value -> value != null).map(Timestamp::toInstant).findFirst();
    }

    public void upsert(PriceDailyRecord record) {
        jdbcTemplate.update(
                """
                INSERT INTO market_data (symbol, trade_date, open, high, low, close, volume, is_synthetic, source_name, source_url)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    open = VALUES(open),
                    high = VALUES(high),
                    low = VALUES(low),
                    close = VALUES(close),
                    volume = VALUES(volume),
                    is_synthetic = VALUES(is_synthetic),
                    source_name = VALUES(source_name),
                    source_url = VALUES(source_url),
                    imported_at = CURRENT_TIMESTAMP
                """,
                record.symbol(),
                Date.valueOf(record.tradeDate()),
                record.open(),
                record.high(),
                record.low(),
                record.close(),
                record.volume(),
                record.synthetic(),
                record.sourceName(),
                record.sourceUrl()
        );
    }
}
