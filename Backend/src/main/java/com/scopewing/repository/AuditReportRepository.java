package com.scopewing.repository;

import com.scopewing.dto.ReportSummaryDto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class AuditReportRepository {

    private final JdbcTemplate jdbcTemplate;

    public AuditReportRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void save(String id, String symbol, Integer score, String reportJson, String ownerEmail) {
        jdbcTemplate.update(
                "INSERT INTO audit_reports (id, symbol, score, report_json, owner_email) VALUES (?, ?, ?, ?, ?)",
                id,
                symbol,
                score,
                reportJson,
                ownerEmail
        );
    }

    public Optional<String> findReportJsonByIdAndOwnerEmail(String id, String ownerEmail) {
        List<String> rows = jdbcTemplate.query(
                "SELECT report_json FROM audit_reports WHERE id = ? AND owner_email = ?",
                (rs, rowNum) -> rs.getString("report_json"),
                id,
                ownerEmail
        );
        return rows.stream().findFirst();
    }

    public List<ReportSummaryDto> findReportSummariesByOwnerEmail(String ownerEmail) {
        return jdbcTemplate.query(
                """
                SELECT id, symbol, created_at, score
                FROM audit_reports
                WHERE owner_email = ?
                ORDER BY created_at DESC
                LIMIT 100
                """,
                (rs, rowNum) -> {
                    java.sql.Timestamp createdAt = rs.getTimestamp("created_at");
                    return new ReportSummaryDto(rs.getString("id"), rs.getString("symbol"),
                            createdAt != null ? createdAt.toInstant() : null,
                            (Integer) rs.getObject("score"));
                },
                ownerEmail
        );
    }
}
