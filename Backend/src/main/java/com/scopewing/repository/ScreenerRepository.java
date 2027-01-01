package com.scopewing.repository;

import com.scopewing.dto.ScreenerResultDto;
import com.scopewing.screener.ScreenerQueryParser.Condition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class ScreenerRepository {

    private static final int RESULT_LIMIT = 100;
    private final NamedParameterJdbcTemplate namedJdbcTemplate;
    private final JdbcTemplate jdbcTemplate;

    public ScreenerRepository(NamedParameterJdbcTemplate namedJdbcTemplate, JdbcTemplate jdbcTemplate) {
        this.namedJdbcTemplate = namedJdbcTemplate;
        this.jdbcTemplate = jdbcTemplate;
    }

    public SearchResults search(List<Condition> conditions) {
        StringBuilder sql = new StringBuilder("""
                SELECT s.symbol, s.company_name, s.sector, s.market_cap_cr, s.pe_ratio, s.pb_ratio,
                       s.roe, s.roce, s.debt_to_equity, s.dividend_yield, s.promoter_holding,
                       s.promoter_pledging, s.profit_growth_3y, s.sales_growth_3y
                FROM stock_fundamentals s
                WHERE
                """);
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        List<String> predicates = new ArrayList<>();
        for (int i = 0; i < conditions.size(); i++) {
            Condition condition = conditions.get(i);
            String parameterName = "metric" + i;
            predicates.add("s." + condition.field().column() + " "
                    + condition.operator().sql() + " :" + parameterName);
            parameters.addValue(parameterName, condition.value());
        }
        sql.append(String.join(" AND ", predicates))
                .append(" ORDER BY s.market_cap_cr DESC, s.symbol ASC LIMIT ")
                .append(RESULT_LIMIT + 1);
        List<ScreenerResultDto> rows = namedJdbcTemplate.query(sql.toString(), parameters, (rs, rowNum) ->
                new ScreenerResultDto(
                        rs.getString("symbol"),
                        rs.getString("company_name"),
                        rs.getString("sector"),
                        null,
                        rs.getBigDecimal("market_cap_cr"),
                        rs.getBigDecimal("pe_ratio"),
                        rs.getBigDecimal("pb_ratio"),
                        rs.getBigDecimal("roe"),
                        rs.getBigDecimal("roce"),
                        rs.getBigDecimal("debt_to_equity"),
                        rs.getBigDecimal("dividend_yield"),
                        rs.getBigDecimal("promoter_holding"),
                        rs.getBigDecimal("promoter_pledging"),
                        rs.getBigDecimal("profit_growth_3y"),
                        rs.getBigDecimal("sales_growth_3y")));
        boolean truncated = rows.size() > RESULT_LIMIT;
        return new SearchResults(truncated ? rows.subList(0, RESULT_LIMIT) : rows, truncated);
    }

    public List<SavedScreenDtoRow> findSavedByUserId(long userId) {
        return jdbcTemplate.query(
                """
                SELECT id, name, query_text, created_at
                FROM saved_screens
                WHERE user_id = ?
                ORDER BY created_at DESC, id DESC
                """,
                (rs, rowNum) -> {
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    return new SavedScreenDtoRow(rs.getLong("id"), rs.getString("name"),
                            rs.getString("query_text"), createdAt == null ? null : createdAt.toInstant());
                },
                userId);
    }

    public SavedScreenDtoRow insertSaved(long userId, String name, String queryText) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO saved_screens (user_id, name, query_text) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, userId);
            statement.setString(2, name);
            statement.setString(3, queryText);
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("The saved screen insert did not return an id.");
        }
        return findSavedByIdAndUserId(key.longValue(), userId)
                .orElseThrow(() -> new IllegalStateException("The saved screen could not be read after insert."));
    }

    public boolean deleteSaved(long id, long userId) {
        return jdbcTemplate.update("DELETE FROM saved_screens WHERE id = ? AND user_id = ?", id, userId) > 0;
    }

    private Optional<SavedScreenDtoRow> findSavedByIdAndUserId(long id, long userId) {
        List<SavedScreenDtoRow> rows = jdbcTemplate.query(
                """
                SELECT id, name, query_text, created_at
                FROM saved_screens
                WHERE id = ? AND user_id = ?
                """,
                (rs, rowNum) -> {
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    return new SavedScreenDtoRow(rs.getLong("id"), rs.getString("name"),
                            rs.getString("query_text"), createdAt == null ? null : createdAt.toInstant());
                },
                id, userId);
        return rows.stream().findFirst();
    }

    public record SavedScreenDtoRow(long id, String name, String queryText, java.time.Instant createdAt) {}

    public record SearchResults(List<ScreenerResultDto> results, boolean truncated) {}
}
