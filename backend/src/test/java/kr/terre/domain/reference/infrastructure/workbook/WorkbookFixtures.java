package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** 실제 회사 자료를 사용하지 않고 모든 값을 시험용으로 만든다. */
final class WorkbookFixtures {
    private WorkbookFixtures() {}

    /**
     * 시험용 기준코드 4개(TNFD · GRI101 · ESRS_E4 · CDSB)가 등록된 PoiCompanyWorkbookReader 를 만든다.
     * extraCodes 를 주면 그 코드들도 추가로 등록된 것처럼 만든다(새로 등록된 기준코드를 받아들이는지 보는 시험용).
     */
    static PoiCompanyWorkbookReader reader(String... extraCodes) {
        // fixedFrameworkRepository() 가 돌려주는 가짜 저장소로 FrameworkService 를 만들고, 그걸로 리더를 만든다.
        return new PoiCompanyWorkbookReader(new FrameworkService(fixedFrameworkRepository(extraCodes)));
    }

    /** 코드 4개(+extraCodes) 를 findAll() 로 돌려주는 가짜 FrameworkRepository. 다른 메서드는 이번 시험에서 쓰지 않는다. */
    private static FrameworkRepository fixedFrameworkRepository(String... extraCodes) {
        // 시험에서 늘 쓰는 공시 기준 4개를 정렬 순서대로 만들고, extraCodes 가 있으면 뒤에 더 붙인다.
        List<Framework> frameworks = new ArrayList<>(List.of(
                new Framework("TNFD", "TNFD", null, 1),
                new Framework("GRI101", "GRI101", null, 2),
                new Framework("ESRS_E4", "ESRS_E4", null, 3),
                new Framework("CDSB", "CDSB", null, 4)));
        int sort = frameworks.size() + 1;
        for (String code : extraCodes) {
            frameworks.add(new Framework(code, code, null, sort++));
        }
        List<Framework> fixed = List.copyOf(frameworks);
        Set<String> fixedCodes = fixed.stream().map(Framework::code).collect(Collectors.toSet());
        // 익명 클래스로 포트를 구현한다. findAll() 과 같은 4(+extraCodes)개를 기준으로 나머지 조회 메서드도 답을 맞춘다.
        return new FrameworkRepository() {
            @Override public Set<String> findExistingCodes(Collection<String> codes) {
                return codes.stream().filter(fixedCodes::contains).collect(Collectors.toSet());
            }
            @Override public boolean existsByCode(String code) { return fixedCodes.contains(code); }
            @Override public List<Framework> findAll() { return fixed; }
            @Override public void lockForRegistration() { throw new UnsupportedOperationException(); }
            @Override public void insert(Framework framework) { throw new UnsupportedOperationException(); }
            @Override public void save(Framework framework) { throw new UnsupportedOperationException(); }
        };
    }

    static XSSFWorkbook workbook() {
        var workbook = new XSSFWorkbook();
        var codes = workbook.createSheet("01_코드표·규칙");
        row(codes, 0, "시험용 코드표");
        row(codes, 1, "압력ID", "압력유형(국문)", "ENCORE 원본 압력명", "5대 직접요인");
        for (int i = 1; i <= 13; i++) {
            row(codes, i + 1, String.format("P%02d", i), "시험 압력 " + i, "Test pressure " + i, "시험 동인");
        }
        int r = 16;
        row(codes, r++, "저장 값", "ENCORE 원본", "점수");
        String[] levels = {"매우높음", "높음", "보통", "낮음", "매우낮음", "연관없음", "데이터없음"};
        for (int i = 0; i < levels.length; i++) {
            row(codes, r++, levels[i], "시험", Math.max(0, 5 - i));
        }
        r++;
        row(codes, r++, "값", "점수", "판정 조건");
        row(codes, r++, "높음", 3, "시험 조건");
        row(codes, r++, "보통", 2, "시험 조건");
        row(codes, r++, "낮음", 1, "시험 조건");
        row(codes, r++, "데이터없음", 0, "시험 조건");
        r++;
        row(codes, r++, "압력수준 ＼ 위치 민감도", "높음(3)", "보통(2)", "낮음(1)", "데이터없음");
        for (String level : levels) {
            row(codes, r++, level, "우선 확인(시험)", "확인(시험)", "참고(시험)", "산정 불가");
        }
        var industry = workbook.createSheet("02_업종-압력");
        List<Object> header = new ArrayList<>(List.of("ksic11_code", "ksic11_name_ko", "isic4_codes", "isic4_names_ko"));
        for (int i = 1; i <= 13; i++) {
            header.add(String.format("P%02d 시험 압력", i));
        }
        header.addAll(List.of("n_encore_rows", "energy_source_mode", "energy_source_id_auto", "version", "ref_date"));
        row(industry, 0, header.toArray());
        List<Object> first = new ArrayList<>(List.of(1110, "시험 업종", "0111", "시험 국제 업종"));
        for (int i = 1; i <= 13; i++) {
            first.add(i == 1 ? "매우 높음" : i == 13 ? "" : "보통");
        }
        first.addAll(List.of(2, "auto", "E01", "test-v1", "2026-10-22"));
        row(industry, 1, first.toArray());
        first.set(0, "35119");
        first.set(1, "시험 발전업");
        row(industry, 2, first.toArray());
        var links = workbook.createSheet("04_KSIC-ISIC연계");
        row(links, 0, "ksic11_code", "isic4_code", "isic4_name_en", "review_flag(복수 ISIC 대응)");
        row(links, 1, "01110", 111, "Test activity one", "Y");
        row(links, 2, "01110", "0112", "Test activity two", "Y");
        var energy = workbook.createSheet("05_발전원(보조)");
        List<Object> energyHeader = new ArrayList<>(List.of("energy_source_id", "energy_source_ko", "encore_activity_en"));
        List<Object> energyRow = new ArrayList<>(List.of("E01", "시험 발전원", "Test energy"));
        for (int i = 1; i <= 13; i++) {
            energyHeader.add(String.format("P%02d 압력", i));
            energyRow.add("낮음");
        }
        row(energy, 0, energyHeader.toArray());
        row(energy, 1, energyRow.toArray());
        var issues = workbook.createSheet("06_이슈-활동");
        row(issues, 0, "issue_id", "issue_name_ko", "linked_pressure_ids", "location_trigger(참고)",
                "activity_id", "activity_group", "activity_name_ko", "mitigation_step", "difficulty", "expected_effect");
        row(issues, 1, "I01", "시험 이슈", "P01,P02", "시험 위치", "A01", "시험 그룹", "시험 활동 1", "복원", "보통", "높음");
        row(issues, 2, "I01", "시험 이슈", "P01,P02", "시험 위치", "A02", "시험 그룹", "시험 활동 2", "회피", "낮음", "높음");
        var indicators = workbook.createSheet("07_프레임워크지표");
        row(indicators, 0, "framework", "indicator_id", "evidence_id", "evidence_name_ko", "evidence_class", "input_type", "supply_channel");
        row(indicators, 1, "TNFD", "Strategy A", "EVID01", "시험 근거 1", "확보완료", "auto", "시험 진단");
        row(indicators, 2, "GRI 101", "101-5-a", "EVID02", "시험 근거 2", "기업입력", "text", "시험 입력");
        return workbook;
    }

    static Row row(Sheet sheet, int index, Object... values) {
        Row row = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            if (values[i] instanceof Number number) {
                row.createCell(i).setCellValue(number.doubleValue());
            } else if (values[i] != null) {
                row.createCell(i).setCellValue(values[i].toString());
            }
        }
        return row;
    }

    static int column(Sheet sheet, String prefix) {
        for (var cell : sheet.getRow(0)) {
            if (cell.getStringCellValue().startsWith(prefix)) {
                return cell.getColumnIndex();
            }
        }
        throw new IllegalArgumentException("시험용 열을 찾을 수 없습니다");
    }

    static byte[] bytes(XSSFWorkbook workbook) throws IOException {
        var output = new ByteArrayOutputStream();
        workbook.write(output);
        return output.toByteArray();
    }

    static void write(Path file, String version) throws IOException {
        try (var workbook = workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(column(sheet, "version")).setCellValue(version);
            Files.write(file, bytes(workbook));
        }
    }
}
