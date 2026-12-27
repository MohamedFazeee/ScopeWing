package com.scopewing.repository;

import com.scopewing.model.AnnouncementRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.util.HexFormat;
import java.util.List;

@Repository
public class AnnouncementRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<AnnouncementRecord> ROW_MAPPER = (rs, rowNum) -> new AnnouncementRecord(
            rs.getString("symbol"),
            rs.getTimestamp("published_at").toInstant(),
            rs.getString("title"),
            rs.getString("url"),
            rs.getString("source_name"),
            rs.getBoolean("is_synthetic")
    );

    public AnnouncementRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<AnnouncementRecord> findBySymbolOrderByPublishedDesc(String symbol) {
        return jdbcTemplate.query(
                """
                SELECT symbol, published_at, title, url, source_name, is_synthetic
                FROM news_alerts
                WHERE UPPER(symbol) = UPPER(?)
                ORDER BY published_at DESC
                """,
                ROW_MAPPER,
                symbol
        );
    }

    public void upsert(AnnouncementRecord record) {
        String hash = computeHash(record.symbol(), record.publishedAt().toString(), record.url(), record.title());
        jdbcTemplate.update(
                """
                INSERT INTO news_alerts (symbol, published_at, title, url, url_hash, source_name, is_synthetic)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    title = VALUES(title),
                    url = VALUES(url),
                    source_name = VALUES(source_name),
                    is_synthetic = VALUES(is_synthetic)
                """,
                record.symbol(),
                Timestamp.from(record.publishedAt()),
                record.title(),
                record.url(),
                hash,
                record.sourceName(),
                record.synthetic()
        );
    }

    public static String computeHash(String symbol, String publishedAt, String url, String title) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String payload = symbol.toUpperCase() + "|" + publishedAt + "|" + url + "|" + title;
            byte[] bytes = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
