package com.scopewing.repository;

import com.scopewing.model.FundamentalsRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class FundamentalsRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<FundamentalsRecord> ROW_MAPPER = (rs, rowNum) -> {
        Timestamp fetched = rs.getTimestamp("fetched_at");
        return new FundamentalsRecord(
                rs.getString("symbol"),
                rs.getString("period_label"),
                rs.getBigDecimal("market_cap_cr"),
                rs.getBigDecimal("pe_ratio"),
                rs.getBigDecimal("pb_ratio"),
                rs.getBigDecimal("debt_to_equity"),
                rs.getBigDecimal("roe_pct"),
                rs.getBigDecimal("revenue_growth_yoy_pct"),
                rs.getBigDecimal("net_margin_pct"),
                rs.getString("source_name"),
                rs.getString("source_url"),
                rs.getBoolean("is_synthetic"),
                fetched != null ? fetched.toInstant() : null
        );
    };

    public FundamentalsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<FundamentalsRecord> findLatestBySymbol(String symbol) {
        List<FundamentalsRecord> rows = jdbcTemplate.query(
                """
                SELECT symbol, period_label, market_cap_cr, pe_ratio, pb_ratio, debt_to_equity,
                       roe_pct, revenue_growth_yoy_pct, net_margin_pct, source_name, source_url, is_synthetic, fetched_at
                FROM company_fundamentals
                WHERE UPPER(symbol) = UPPER(?)
                ORDER BY fetched_at DESC, period_label DESC
                LIMIT 1
                """,
                ROW_MAPPER,
                symbol
        );
        return rows.stream().findFirst();
    }

    public Optional<FundamentalsRecord> findBySymbolAndPeriod(String symbol, String periodLabel) {
        List<FundamentalsRecord> rows = jdbcTemplate.query(
                """
                SELECT symbol, period_label, market_cap_cr, pe_ratio, pb_ratio, debt_to_equity,
                       roe_pct, revenue_growth_yoy_pct, net_margin_pct, source_name, source_url, is_synthetic, fetched_at
                FROM company_fundamentals
                WHERE UPPER(symbol) = UPPER(?) AND period_label = ?
                LIMIT 1
                """,
                ROW_MAPPER,
                symbol,
                periodLabel
        );
        return rows.stream().findFirst();
    }

    public void upsert(FundamentalsRecord record) {
        jdbcTemplate.update(
                """
                INSERT INTO company_fundamentals (
                    symbol, period_label, market_cap_cr, pe_ratio, pb_ratio, debt_to_equity,
                    roe_pct, revenue_growth_yoy_pct, net_margin_pct, source_name, source_url, is_synthetic
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    market_cap_cr = VALUES(market_cap_cr),
                    pe_ratio = VALUES(pe_ratio),
                    pb_ratio = VALUES(pb_ratio),
                    debt_to_equity = VALUES(debt_to_equity),
                    roe_pct = VALUES(roe_pct),
                    revenue_growth_yoy_pct = VALUES(revenue_growth_yoy_pct),
                    net_margin_pct = VALUES(net_margin_pct),
                    source_name = VALUES(source_name),
                    source_url = VALUES(source_url),
                    is_synthetic = VALUES(is_synthetic),
                    fetched_at = CURRENT_TIMESTAMP
                """,
                record.symbol(),
                record.periodLabel(),
                record.marketCapCr(),
                record.peRatio(),
                record.pbRatio(),
                record.debtToEquity(),
                record.roePct(),
                record.revenueGrowthYoyPct(),
                record.netMarginPct(),
                record.sourceName(),
                record.sourceUrl(),
                record.synthetic()
        );
    }
}
