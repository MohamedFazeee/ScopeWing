package com.scopewing.repository;

import com.scopewing.dto.WatchlistItemDto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

@Repository
public class WatchlistRepository {

    private final JdbcTemplate jdbcTemplate;

    public WatchlistRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<WatchlistItemDto> findByOwnerEmail(String email) {
        return jdbcTemplate.query(
                """
                SELECT c.symbol, c.name, c.exchange, w.created_at
                FROM watchlist_items w
                JOIN users u ON u.id = w.user_id
                JOIN companies c ON c.symbol = w.symbol
                WHERE u.email = ?
                ORDER BY w.created_at DESC
                """,
                (rs, rowNum) -> {
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    return new WatchlistItemDto(rs.getString("symbol"), rs.getString("name"),
                            rs.getString("exchange"), createdAt != null ? createdAt.toInstant() : null);
                },
                email
        );
    }

    public void add(long userId, String symbol) {
        jdbcTemplate.update(
                "INSERT INTO watchlist_items (user_id, symbol) VALUES (?, ?) ON DUPLICATE KEY UPDATE symbol = VALUES(symbol)",
                userId, symbol
        );
    }

    public void remove(long userId, String symbol) {
        jdbcTemplate.update("DELETE FROM watchlist_items WHERE user_id = ? AND symbol = ?", userId, symbol);
    }
}
