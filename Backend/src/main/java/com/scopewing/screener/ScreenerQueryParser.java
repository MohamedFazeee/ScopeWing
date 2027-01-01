package com.scopewing.screener;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ScreenerQueryParser {

    private static final Pattern CONDITION = Pattern.compile(
            "^\\s*([a-z][a-z0-9_]*)\\s*(>=|<=|>|<|=)\\s*(-?(?:\\d+(?:\\.\\d*)?|\\.\\d+))\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SEPARATOR = Pattern.compile("\\s+AND\\s+", Pattern.CASE_INSENSITIVE);
    private static final int MAX_CONDITIONS = 12;

    private ScreenerQueryParser() {}

    public static List<Condition> parse(String query) {
        if (query == null || query.isBlank()) {
            throw invalid("Enter at least one screening condition.");
        }
        if (query.length() > 500) {
            throw invalid("Screening queries must be 500 characters or fewer.");
        }

        String[] parts = SEPARATOR.split(query, -1);
        if (parts.length > MAX_CONDITIONS) {
            throw invalid("A screen can contain at most " + MAX_CONDITIONS + " conditions.");
        }

        List<Condition> conditions = new ArrayList<>(parts.length);
        for (String part : parts) {
            Matcher matcher = CONDITION.matcher(part);
            if (!matcher.matches()) {
                throw invalid("Use conditions like pe_ratio < 25 joined with AND.");
            }

            Field field;
            try {
                field = Field.valueOf(matcher.group(1).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw invalid("Field '" + matcher.group(1) + "' is not supported.");
            }
            String number = matcher.group(3);
            if (number.length() > 20) {
                throw invalid("Numeric values must have at most 20 characters.");
            }

            BigDecimal value;
            try {
                value = new BigDecimal(number);
            } catch (NumberFormatException ex) {
                throw invalid("Enter a valid numeric value.");
            }
            if (value.precision() > 18 || Math.max(0, value.scale()) > 6) {
                throw invalid("Numeric values support up to 18 digits and 6 decimal places.");
            }
            conditions.add(new Condition(field, Operator.from(matcher.group(2)), value));
        }
        return List.copyOf(conditions);
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public enum Field {
        MARKET_CAP_CR("market_cap_cr"),
        PE_RATIO("pe_ratio"),
        PB_RATIO("pb_ratio"),
        ROE("roe"),
        ROCE("roce"),
        DEBT_TO_EQUITY("debt_to_equity"),
        DIVIDEND_YIELD("dividend_yield"),
        PROMOTER_HOLDING("promoter_holding"),
        PROMOTER_PLEDGING("promoter_pledging"),
        PROFIT_GROWTH_3Y("profit_growth_3y"),
        SALES_GROWTH_3Y("sales_growth_3y");

        private final String column;

        Field(String column) {
            this.column = column;
        }

        public String column() {
            return column;
        }
    }

    public enum Operator {
        GREATER_THAN(">"),
        LESS_THAN("<"),
        GREATER_OR_EQUAL(">="),
        LESS_OR_EQUAL("<="),
        EQUAL("=");

        private final String sql;

        Operator(String sql) {
            this.sql = sql;
        }

        public String sql() {
            return sql;
        }

        private static Operator from(String value) {
            return switch (value) {
                case ">" -> GREATER_THAN;
                case "<" -> LESS_THAN;
                case ">=" -> GREATER_OR_EQUAL;
                case "<=" -> LESS_OR_EQUAL;
                case "=" -> EQUAL;
                default -> throw new IllegalStateException("Unsupported parsed operator.");
            };
        }
    }

    public record Condition(Field field, Operator operator, BigDecimal value) {}
}
