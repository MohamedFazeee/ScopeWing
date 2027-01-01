package com.scopewing.screener;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScreenerQueryParserTest {

    @Test
    void parsesWhitelistedNumericConditionsJoinedByAnd() {
        var conditions = ScreenerQueryParser.parse(
                "pe_ratio < 25 AND market_cap_cr >= 5000 AND roe > 15.5");

        assertEquals(3, conditions.size());
        assertEquals(ScreenerQueryParser.Field.PE_RATIO, conditions.get(0).field());
        assertEquals(ScreenerQueryParser.Operator.LESS_THAN, conditions.get(0).operator());
        assertEquals(new BigDecimal("5000"), conditions.get(1).value());
        assertEquals(new BigDecimal("15.5"), conditions.get(2).value());
    }

    @Test
    void rejectsUnknownFieldsAndSqlLikeInput() {
        ResponseStatusException unknown = assertThrows(ResponseStatusException.class,
                () -> ScreenerQueryParser.parse("password_hash = 1"));
        ResponseStatusException injection = assertThrows(ResponseStatusException.class,
                () -> ScreenerQueryParser.parse("roe > 1 OR 1=1"));

        assertEquals(400, unknown.getStatusCode().value());
        assertEquals(400, injection.getStatusCode().value());
    }

    @Test
    void rejectsEmptyTrailingAndExcessiveConditions() {
        assertThrows(ResponseStatusException.class, () -> ScreenerQueryParser.parse(""));
        assertThrows(ResponseStatusException.class, () -> ScreenerQueryParser.parse("roe > 10 AND "));
        assertThrows(ResponseStatusException.class, () -> ScreenerQueryParser.parse(
                "roe > 1 AND roce > 1 AND pe_ratio < 2 AND pb_ratio < 2 AND market_cap_cr > 1 "
                        + "AND debt_to_equity < 2 AND dividend_yield > 1 AND promoter_holding > 1 "
                        + "AND promoter_pledging < 1 AND profit_growth_3y > 1 AND sales_growth_3y > 1 "
                        + "AND roe > 2 AND roce > 2"));
    }
}
