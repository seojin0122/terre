package kr.terre.domain.reference.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.terre.domain.reference.model.IndustryMatch;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.databind.ObjectMapper;

class IndustryRepositoryAdapterTest {

    @Test
    void 매핑_출처와_압력_근거와_후보를_단건_SQL_한번으로_읽는다() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        var repository = new IndustryRepositoryAdapter(mock(IndustryJpaRepository.class), db, new ObjectMapper());
        var result = new IndustryMatch("01110", "합성 업종", List.of(new IndustryMatch.Isic("0111", "합성 근거")), 1, null);
        when(db.query(anyString(), any(RowMapper.class), eq("01110"))).thenReturn(List.of(result));

        assertThat(repository.findByCode("01110")).contains(result);

        var sql = ArgumentCaptor.forClass(String.class);
        verify(db).query(sql.capture(), any(RowMapper.class), eq("01110"));
        verifyNoMoreInteractions(db);
        assertThat(sql.getValue()).contains("WITH latest_mapping", "LEFT JOIN LATERAL", "i.scheme='KSIC11' AND i.code=?");
    }
}
