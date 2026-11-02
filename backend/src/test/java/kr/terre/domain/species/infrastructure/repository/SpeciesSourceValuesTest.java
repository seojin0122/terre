package kr.terre.domain.species.infrastructure.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

class SpeciesSourceValuesTest {
    private static final String PUBLIC="source.aaaaaaaaaaaaaaaaaaaa", PRIVATE="source.bbbbbbbbbbbbbbbbbbbb";
    private final ObjectMapper json=new ObjectMapper();
    private final JdbcRegionSpeciesRepository repository=new JdbcRegionSpeciesRepository(mock(JdbcTemplate.class),json);

    @Test void 원본_허용목록과_버전이_없는_이전자료는_공개하지않는다() {
        for (Map<String,Object> data:List.of(Map.<String,Object>of("fieldKeys",List.of(PUBLIC),"values",List.of("private")),
                Map.<String,Object>of("keyVersion",1,"fieldKeys",List.of(PUBLIC),"values",List.of("private"),"displayAllowedKeys",List.of(PUBLIC))))
            assertThat(repository.sourceValues(json.writeValueAsString(data))).isEmpty();
    }
    @Test void 현재_열_설정과_무관하게_각_원본의_공개_값만_읽는다() {
        var data=Map.of("keyVersion",2,"fieldKeys",List.of(PUBLIC,PRIVATE),"values",List.of("author","private-observation"),
                "displayAllowedKeys",List.of(PUBLIC));
        assertThat(repository.sourceValues(json.writeValueAsString(data))).containsOnlyKeys(PUBLIC).containsEntry(PUBLIC,"author");
    }
    @Test void 빈값과_숫자값을_유지한다() {
        var data=new LinkedHashMap<String,Object>();
        data.put("keyVersion",2);data.put("fieldKeys",List.of(PUBLIC,PRIVATE));
        data.put("values",java.util.Arrays.asList(null,2024));data.put("displayAllowedKeys",List.of(PUBLIC,PRIVATE));
        assertThat(repository.sourceValues(json.writeValueAsString(data))).containsEntry(PUBLIC,null).containsEntry(PRIVATE,"2024");
    }
    @Test void 중복키_손상된_허용목록과_없는열_참조를_거절한다() {
        for (Object allowed:List.of(List.of(PUBLIC,PUBLIC),List.of("geom"),List.of(PRIVATE),"not-an-array")) {
            var data=Map.of("keyVersion",2,"fieldKeys",List.of(PUBLIC),"values",List.of("private"),"displayAllowedKeys",allowed);
            assertThat(repository.sourceValues(json.writeValueAsString(data))).isEmpty();
        }
        assertThat(repository.sourceValues(json.writeValueAsString(Map.of("keyVersion",2,"fieldKeys",List.of(PUBLIC,PUBLIC),
                "values",List.of("one","two"),"displayAllowedKeys",List.of(PUBLIC))))).isEmpty();
    }
}
