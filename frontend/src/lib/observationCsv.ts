// 종 관측 기록 CSV 읽기 규칙(#67 · #62, 완성본 CsvText · ObservationCsv 와 같은 규칙). 가짜 API 가 서버 대신 쓴다.
// 화면은 이 규칙으로 미리 막지 않는다(행 수 · 형식의 최종 판정은 서버). 규칙을 바꾸면 tests/projectObservationCsv.test.mjs 도 같이 바꾼다.
//   머리줄: 종명, 위도, 경도, 관측일 (순서는 자유, 다른 칸은 무시)
//   위도 · 경도: 둘 다 적거나 둘 다 비운다. 국내 범위만
//   관측일: 2024-05-17 · 2024-05 · 2024 (구분자 - . /, 한 자리 월 · 일 가능). 오늘보다 뒤일 수 없다
//   한 파일에 5만 행(머리줄 · 빈 줄 빼고, 따옴표 안 줄바꿈은 한 행). 틀린 행이 하나라도 있으면 아무것도 저장하지 않는다

export const OBSERVATION_MAX_ROWS = 50_000;
/** 틀린 행은 이만큼만 알려 준다(나머지는 수만 센다) */
export const OBSERVATION_MAX_ERRORS = 100;
const HEADERS = ['종명', '위도', '경도', '관측일'];

export type ObservedPrecision = 'DAY' | 'MONTH' | 'YEAR';

/** 읽은 행. lat · lng 가 null 이면 좌표 없는 행. observedOn 은 yyyy-MM-dd(달 · 해만 있으면 그 첫날) */
export interface ObservationCsvRow {
  rowNo: number;
  speciesName: string;
  lat: number | null;
  lng: number | null;
  observedOn: string;
  precision: ObservedPrecision;
}

/** 읽은 결과. errorCount 가 0 이어야 저장한다. errors 는 앞의 100개까지 */
export interface ObservationCsvParsed {
  rows: ObservationCsvRow[];
  errors: { row: number; reason: string }[];
  errorCount: number;
}

/** UTF-8(BOM 있어도 됨)로 읽고, 틀린 글자가 있으면 엑셀 기본 저장 형식(CP949)으로 다시 읽는다 */
export function decodeCsv(bytes: ArrayBuffer | Uint8Array): string {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch {
    // WHATWG 의 euc-kr 은 CP949(windows-949)다
    return new TextDecoder('euc-kr').decode(bytes);
  }
}

/**
 * 따옴표("…")로 감싼 칸 안의 쉼표 · 줄바꿈을 지키며 CSV 를 줄 · 칸으로 나눈다. 줄 끝은 CRLF · LF · CR.
 * unclosedRow: 따옴표가 끝까지 닫히지 않으면 그 따옴표를 연 줄(엑셀 행 번호), 없으면 0
 */
export function splitCsv(text: string): { rows: string[][]; unclosedRow: number } {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = '';
  let quoted = false;
  let openedAt = 0;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (quoted) {
      if (c === '"' && text[i + 1] === '"') {
        cell += '"';
        i++;
      } else if (c === '"') quoted = false;
      else cell += c;
    } else if (c === '"') {
      quoted = true;
      openedAt = rows.length + 1;
    } else if (c === ',') {
      row.push(cell);
      cell = '';
    } else if (c === '\n' || c === '\r') {
      if (c === '\r' && text[i + 1] === '\n') i++;
      row.push(cell);
      cell = '';
      rows.push(row);
      row = [];
    } else cell += c;
  }
  if (cell || row.length) {
    row.push(cell);
    rows.push(row);
  }
  return { rows, unclosedRow: quoted ? openedAt : 0 };
}

const only = (row: number, reason: string): ObservationCsvParsed => ({ rows: [], errors: [{ row, reason }], errorCount: 1 });

/** today 는 yyyy-MM-dd(사용자 시간대의 오늘) */
export function parseObservationCsv(text: string, today: string): ObservationCsvParsed {
  const split = splitCsv(text);
  if (split.unclosedRow > 0) {
    return only(split.unclosedRow, '따옴표(")가 닫히지 않았습니다. 칸을 따옴표로 감쌌다면 끝에도 따옴표를 붙여 주세요');
  }
  const lines = split.rows;
  if (!lines.length) return only(1, '빈 파일입니다');
  const head = lines[0].map(h => h.trim().replaceAll('﻿', ''));
  const col = HEADERS.map(h => head.indexOf(h));
  const missing = HEADERS.findIndex((_, i) => col[i] < 0);
  if (missing >= 0) return only(1, `머리줄에 '${HEADERS[missing]}' 칸이 없습니다 (${HEADERS.join(', ')})`);

  const rows: ObservationCsvRow[] = [];
  const errors: ObservationCsvParsed['errors'] = [];
  let errorCount = 0;
  let dataRows = 0;
  for (let i = 1; i < lines.length; i++) {
    const cells = lines[i];
    if (cells.every(c => !c.trim())) continue; // 빈 줄은 건너뛴다
    dataRows++;
    const rowNo = i + 1; // 엑셀에서 보이는 행 번호(머리줄이 1행)
    if (dataRows > OBSERVATION_MAX_ROWS) {
      return only(rowNo, `한 파일에 ${OBSERVATION_MAX_ROWS}행까지 올릴 수 있습니다`);
    }
    const [name, lat, lng, day] = col.map(c => (cells[c] ?? '').trim());
    const la = lat ? number(lat) : null;
    const ln = lng ? number(lng) : null;
    const on = day ? observedDate(day) : null;
    const reason = !name ? '종명이 비었습니다'
      : name.length > 200 ? '종명이 너무 깁니다(200자까지)'
      : !lat !== !lng ? '위도와 경도는 둘 다 적거나 둘 다 비워 주세요'
      : lat && (la == null || ln == null) ? '위도 · 경도는 숫자로 적어 주세요(예: 34.7604, 127.6622)'
      : la != null && ln != null && (la < 33 || la > 39 || ln < 124 || ln > 132) ? '국내 위치(위도 33~39, 경도 124~132)만 받을 수 있습니다'
      : !day ? '관측일이 비었습니다'
      : !on ? '관측일은 2024-05-17 · 2024-05 · 2024 처럼 적어 주세요'
      : on.date > today ? '관측일이 오늘보다 뒤입니다'
      : null;
    if (reason) {
      errorCount++;
      if (errors.length < OBSERVATION_MAX_ERRORS) errors.push({ row: rowNo, reason });
      continue;
    }
    rows.push({ rowNo, speciesName: name, lat: la, lng: ln, observedOn: on!.date, precision: on!.precision });
  }
  if (!dataRows) return only(2, '기록이 한 줄도 없습니다');
  return { rows: errorCount ? [] : rows, errors, errorCount };
}

/** 숫자 칸. 천 단위 쉼표는 지우고 읽는다. 숫자가 아니거나 무한대면 null */
function number(s: string): number | null {
  const t = s.replaceAll(',', '');
  // Number('') · Number('0x10') 처럼 Java Double.parseDouble 이 받지 않는 꼴은 숫자로 보지 않는다
  if (!/^[+-]?(\d+\.?\d*|\.\d+)(e[+-]?\d+)?$/i.test(t)) return null;
  const v = Number(t);
  return Number.isFinite(v) ? v : null;
}

/** "2024-05-17" · "2024-05" · "2024"(구분자 . / 도 됨) → 날짜와 정밀도. 달 · 해만 있으면 그 첫날. 없는 날짜면 null */
export function observedDate(s: string): { date: string; precision: ObservedPrecision } | null {
  const t = s.trim().replace(/[./]/g, '-');
  const m = t.match(/^(\d{4})(?:-(\d{1,2})(?:-(\d{1,2}))?)?$/);
  if (!m) return null;
  const y = Number(m[1]);
  const mo = Number(m[2] ?? 1);
  const d = Number(m[3] ?? 1);
  if (!m[2] && y < 1800) return null;
  const last = new Date(Date.UTC(y, mo, 0)).getUTCDate();
  if (mo < 1 || mo > 12 || d < 1 || d > last) return null;
  const date = `${String(y).padStart(4, '0')}-${String(mo).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
  return { date, precision: m[3] ? 'DAY' : m[2] ? 'MONTH' : 'YEAR' };
}
