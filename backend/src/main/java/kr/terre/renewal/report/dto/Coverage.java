package kr.terre.renewal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * 공시 기준 하나의 대응률. 사람이 입력하지 않고 근거항목마다 충족 여부로 계산한다.
 * 대응률은 "공시 통과 확률"이 아니라 "근거 준비 수준"이다. 사업장 하나 기준이거나 기업 단위(사업장별 계산 후 취합)다.
 *
 * @param total     전체 근거항목 수
 * @param counts    근거 분류(SECURED 확보완료 · OBTAINABLE 확보가능 · CORP_INPUT 기업입력)별 근거항목 수
 * @param pct       대응률 = 충족된 근거항목 ÷ 전체 근거항목 (반올림 %)
 * @param fulfilled 충족된 근거항목 수
 * @param explained 충족하지 못했지만 사유를 적은(설명 완료) 근거항목 수. 대응률에는 넣지 않는다
 * @param name      기준 이름. 여러 기준을 나란히 보여 주는 화면에서만 채우고, 없으면 JSON 에서 뺀다
 */
public record Coverage(String framework, int total, Map<String, Long> counts, long pct, long fulfilled, long explained,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String name) {

    /** The canonical screen indexes all three categories directly, including categories with no rows. */
    public Coverage {
        var complete=new java.util.LinkedHashMap<String,Long>();
        complete.put("SECURED",0L);complete.put("OBTAINABLE",0L);complete.put("CORP_INPUT",0L);
        if(counts!=null)counts.forEach((key,value)->{if(key!=null && value!=null)complete.put(key,value);});
        counts=java.util.Collections.unmodifiableMap(complete);
    }

    public Coverage withName(String name) {
        return new Coverage(framework, total, counts, pct, fulfilled, explained, name);
    }
}
