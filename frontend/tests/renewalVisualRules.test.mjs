// 화면 규칙(docs/screen-rules-109.md)이 CSS 에 남아 있는지 본다. 화면을 그리지 않고 CSS 글만 읽는다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

const css = name => readFileSync(new URL(`../src/renewal/styles/${name}`, import.meta.url), 'utf8');
const remodel = css('remodel.css');
const report = css('report.css');

// 처음 나오는 :root 블록(겉모습 토큰)에서 변수 값을 읽는다
const root = remodel.slice(remodel.indexOf(':root{'), remodel.indexOf('}', remodel.indexOf(':root{')));
const token = name => root.match(new RegExp(`--${name}:\\s*([^;]+);`))?.[1].trim();

const lin = c => { c /= 255; return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
const lum = hex => { const n = parseInt(hex.slice(1), 16); return 0.2126 * lin(n >> 16) + 0.7152 * lin((n >> 8) & 255) + 0.0722 * lin(n & 255); };
const contrast = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };

test('글자 색 세 단계는 흰 바탕과 옅은 회색 상자 위에서 대비 4.5:1 이상이다', () => {
  for (const ink of ['ink', 'ink-2', 'ink-3']) {
    const fg = token(ink);
    assert.match(fg ?? '', /^#[0-9a-f]{6}$/i, `--${ink} 값`);
    for (const [bgName, bg] of [['흰 바탕', '#ffffff'], ['--soft', token('soft')], ['--bg', token('bg')]]) {
      assert.ok(contrast(fg, bg) >= 4.5, `--${ink}(${fg}) · ${bgName}(${bg}) 대비 ${contrast(fg, bg).toFixed(2)}`);
    }
  }
});

test('글자 크기 단계가 정해져 있다', () => {
  assert.deepEqual(['xs', 'sm', 'md', 'lg', 'xl', '2xl'].map(k => token(`fs-${k}`)), ['12px', '13px', '14px', '16px', '20px', '24px']);
});

test('보고서 화면에는 12px 보다 작은 글자가 없다', () => {
  const rules = [...report.matchAll(/([^{}]+)\{([^{}]*)\}/g), ...remodel.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
    .filter(([, sel]) => /report-page|report-|\.ind2|\.ind-cols|\.disc/.test(sel));
  const small = rules.flatMap(([, sel, body]) => [...body.matchAll(/font-size:\s*([0-9.]+)px/g)]
    .filter(m => Number(m[1]) < 12).map(m => `${sel.trim()} → ${m[1]}px`));
  assert.deepEqual(small, []);
});

test('보고서의 공시 항목 묶음은 선이 아니라 옅은 회색 상자다', () => {
  const disc = remodel.match(/\.page\.report-page \.disc\{([^}]*)\}/)?.[1] ?? '';
  assert.match(disc, /background:var\(--soft\)/);
  assert.match(disc, /border-radius:/);
  const row = remodel.match(/\.page\.report-page \.disc \.ind2\{([^}]*)\}/)?.[1] ?? '';
  assert.match(row, /background:#fff/, '상자 안의 근거항목은 흰 줄');
});

test('메뉴는 지금 메뉴만 진하고, 나머지 메뉴의 색 네모는 옅게 둔다', () => {
  const idle = remodel.match(/\.side\.rail nav a:not\(\.on\) \.sq\{([^}]*)\}/)?.[1] ?? '';
  assert.match(idle, /color-mix\(in srgb,var\(--c(,var\(--m-mat\))?\)\s*\d+%,transparent\)/, '바탕은 투명도를 준 제 색');
  assert.match(remodel, /\.side\.rail nav a\.on\{[^}]*font-weight:700/, '지금 메뉴 이름은 굵게');
});

test('지도를 덮는 카드에는 접기 손잡이가 있고, 접으면 검색 줄이 카드 자리까지 넓어진다', () => {
  assert.match(remodel, /\.scene\.embedded:has\(\.panel\.folded\)\{--side-w:0px\}/);
  assert.match(remodel, /\.scene\.embedded \.panel-fold\{[^}]*right:var\(--side-w\)/);
});

test('AI 분석 쪽 띠: 실패한 쪽은 후보가 있어도 실패 색을 지키고, 후보는 테두리로 · 진한 초록 칸의 글자 인식 체크는 흰색이다', () => {
  // 선택자 그대로 찾아 그 규칙의 본문을 읽는다(정규식을 쓰지 않는다)
  const rule = sel => { const at = remodel.indexOf(`${sel}{`); return at < 0 ? '' : remodel.slice(at + sel.length + 1, remodel.indexOf('}', at)); };
  const failHit = rule('.da-strip .pg.fail.hit');
  assert.match(failHit, /background:#fde8e6/, '실패 바탕을 유지한다');
  assert.match(failHit, /inset 0 0 0 2px #157a49/, '후보는 초록 테두리로 함께 보인다');
  // 같은 우선순위의 .pg.hit 보다 뒤 · 더 구체적인 규칙이어야 실패가 이긴다
  assert.ok(remodel.indexOf('.da-strip .pg.fail.hit{') > remodel.indexOf('.da-strip .pg.hit{'));
  assert.match(rule('.da-strip .pg.hit.ocr::before'), /color:#fff/);
  assert.ok(contrast('#ffffff', '#157a49') >= 4.5, '흰 숫자 · 체크와 진한 초록 칸');
  assert.ok(contrast('#b42318', '#fde8e6') >= 4.5, '실패 쪽 숫자');
  // 다시 분석 중인 쪽은 앞서 찾은 후보가 있어도 보는 중 표시가 먼저다
  assert.match(rule('.da-strip .pg.ai.hit'), /background:var\(--ai-soft\)/);
});

test('홈 단계 화살표는 카드 밖 칸에 있고, 한 열(760px 이하)에서는 숨긴다 · 두 열에서는 줄 끝 화살표를 숨긴다', () => {
  assert.match(remodel, /\.home-step-arrow\{position:absolute;right:-8px;top:50%/);
  const narrow = remodel.slice(remodel.indexOf('@media (max-width:760px){.home-profile'));
  assert.match(narrow.slice(0, narrow.indexOf('}}') + 2), /\.home-step-arrow\{display:none\}/);
  assert.match(remodel, /@media \(max-width:1100px\)\{[^@]*\.home-step-cell:nth-child\(2\) \.home-step-arrow\{display:none\}/);
  assert.equal(/\.home-step:not\(:last-child\)::after/.test(remodel), false, '카드에 붙은 옛 화살표가 남지 않는다');
});
