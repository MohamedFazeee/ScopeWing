package com.scopewing.repository;

import com.scopewing.screener.ScreenerQueryParser;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
class ScreenerRepositoryTest {

    @Test
    void bindsMetricValuesInsteadOfInterpolatingThemIntoSql() {
        NamedParameterJdbcTemplate namedJdbcTemplate = org.mockito.Mockito.mock(NamedParameterJdbcTemplate.class);
        JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
        when(namedJdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        ScreenerRepository repository = new ScreenerRepository(namedJdbcTemplate, jdbcTemplate);

        repository.search(ScreenerQueryParser.parse("pe_ratio < 25"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(namedJdbcTemplate).query(sql.capture(), parameters.capture(), any(RowMapper.class));
        assertTrue(sql.getValue().contains("s.pe_ratio < :metric0"));
        assertFalse(sql.getValue().contains("25"));
        assertEquals(new BigDecimal("25"), parameters.getValue().getValue("metric0"));
    }
}
