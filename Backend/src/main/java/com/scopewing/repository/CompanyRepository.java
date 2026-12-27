package com.scopewing.repository;

import com.scopewing.model.CompanyRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class CompanyRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<CompanyRecord> ROW_MAPPER = (rs, rowNum) -> {
        Timestamp updated = rs.getTimestamp("updated_at");
        return new CompanyRecord(
                rs.getString("symbol"),
                rs.getString("cin"),
                rs.getString("name"),
                rs.getString("exchange"),
                rs.getString("status"),
                rs.getBoolean("is_synthetic"),
                rs.getString("source_name"),
                rs.getString("source_url"),
                updated != null ? updated.toInstant() : null
        );
    };

    public CompanyRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<CompanyRecord> findAll() {
        return jdbcTemplate.query(
                "SELECT symbol, cin, name, exchange, status, is_synthetic, source_name, source_url, updated_at FROM companies ORDER BY symbol",
                ROW_MAPPER
        );
    }

    public Optional<CompanyRecord> findBySymbol(String symbol) {
        List<CompanyRecord> rows = jdbcTemplate.query(
                "SELECT symbol, cin, name, exchange, status, is_synthetic, source_name, source_url, updated_at FROM companies WHERE UPPER(symbol) = UPPER(?)",
                ROW_MAPPER,
                symbol
        );
        return rows.stream().findFirst();
    }

    public Optional<CompanyRecord> findByCin(String cin) {
        List<CompanyRecord> rows = jdbcTemplate.query(
                "SELECT symbol, cin, name, exchange, status, is_synthetic, source_name, source_url, updated_at FROM companies WHERE UPPER(cin) = UPPER(?)",
                ROW_MAPPER,
                cin
        );
        return rows.stream().findFirst();
    }

    public int count() {
        Integer value = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM companies", Integer.class);
        return value != null ? value : 0;
    }

    public void upsert(CompanyRecord record) {
        jdbcTemplate.update(
                """
                INSERT INTO companies (symbol, cin, name, exchange, status, is_synthetic, source_name, source_url)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    cin = VALUES(cin),
                    name = VALUES(name),
                    exchange = VALUES(exchange),
                    status = VALUES(status),
                    is_synthetic = VALUES(is_synthetic),
                    source_name = VALUES(source_name),
                    source_url = VALUES(source_url)
                """,
                record.symbol(),
                record.cin(),
                record.name(),
                record.exchange(),
                record.status(),
                record.synthetic(),
                record.sourceName(),
                record.sourceUrl()
        );
    }

    public void insertYahooListingIfAbsent(CompanyRecord record) {
        jdbcTemplate.update(
                """
                INSERT IGNORE INTO companies
                    (symbol, cin, name, exchange, status, is_synthetic, source_name, source_url)
                VALUES (?, NULL, ?, ?, ?, FALSE, ?, ?)
                """,
                record.symbol(),
                record.name(),
                record.exchange(),
                record.status(),
                record.sourceName(),
                record.sourceUrl()
        );
    }
}
