import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { test } from 'node:test';
import { displayDateTime } from '../src/renewal/lib/dateTime.ts';

test('같은 진단의 UTC 이력과 오프셋이 있는 최신 결과를 같은 한국 시각으로 표시한다', () => {
  const latest = '2026-11-11T13:25:38.388898+09:00';
  const history = '2026-11-11T04:25:38.388898Z';
  assert.equal(displayDateTime(latest), '2026-11-11 13:25');
  assert.equal(displayDateTime(history), displayDateTime(latest));
});

test('내보내기 이력의 UTC도 진단과 같은 표기 규칙을 사용한다', () => {
  assert.equal(displayDateTime('2026-11-11T04:29:38.318833Z'), '2026-11-11 13:29');
});

test('한국 자정 전후와 연말의 날짜 경계를 변환하고 24시로 표시하지 않는다', () => {
  assert.equal(displayDateTime('2026-11-11T14:59:59Z'), '2026-11-11 23:59');
  assert.equal(displayDateTime('2026-11-11T15:00:00Z'), '2026-11-12 00:00');
  assert.equal(displayDateTime('2026-12-31T15:00:00Z'), '2027-01-01 00:00');
});

test('음수 오프셋도 날짜의 앞부분을 잘라 쓰지 않고 같은 순간을 표시한다', () => {
  assert.equal(displayDateTime('2026-11-10T23:25:38-05:00'), '2026-11-11 13:25');
});

test('시각 미기록과 잘못된 값은 예외나 0 대신 정보 없음으로 표시한다', () => {
  for (const value of [null, undefined, '', ' ', 'not-a-date']) {
    assert.equal(displayDateTime(value), '시각 정보 없음');
  }
});

test('PC나 CI 실행 환경의 시간대가 달라도 한국 시각은 바뀌지 않는다', () => {
  const moduleUrl = new URL('../src/renewal/lib/dateTime.ts', import.meta.url).href;
  const program = `import { displayDateTime } from ${JSON.stringify(moduleUrl)}; process.stdout.write(displayDateTime('2026-11-11T04:25:38Z'));`;
  for (const TZ of ['UTC', 'America/Los_Angeles', 'Asia/Tokyo']) {
    const result = spawnSync(process.execPath, ['--experimental-strip-types', '--input-type=module', '-e', program], {
      env: { ...process.env, TZ }, encoding: 'utf8', timeout: 10000,
    });
    assert.equal(result.status, 0, result.stderr);
    assert.equal(result.stdout, '2026-11-11 13:25', TZ);
  }
});
