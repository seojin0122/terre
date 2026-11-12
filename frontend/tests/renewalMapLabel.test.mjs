// 지역 이름표가 고른 사업장 점과 겹칠 때만 사업장 오른쪽으로 비켜 두는지 확인한다(사업장 이름표는 왼쪽 위, 반경 글자는 아래)
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { regionLabelOffset } from '../src/renewal/lib/map/labelPlacement.ts';

test('사업장 점이 지역 이름표 안에 있으면 이름표 왼쪽 끝이 점 오른쪽에 오도록 옮긴다', () => {
  // 배포 화면에서 잰 값: 이름표 기준점(484, 420), 90×31, 사업장 점(507, 422)
  const [dx, dy] = regionLabelOffset({ x: 484, y: 420 }, { x: 507, y: 422 }, 90, 31);
  const left = 484 + dx - 90 / 2;
  assert.ok(left >= 507 + 14, `이름표 왼쪽 ${left}가 점에서 떨어져야 한다`);
  assert.equal(420 + dy, 422, '세로는 점과 같은 높이');
});

test('충분히 떨어져 있으면 제자리에 둔다', () => {
  assert.deepEqual(regionLabelOffset({ x: 300, y: 300 }, { x: 507, y: 422 }, 90, 31), [0, 0]);
});

test('고른 사업장이 없거나 이름표 크기를 아직 모르면 제자리에 둔다', () => {
  assert.deepEqual(regionLabelOffset({ x: 484, y: 420 }, null, 90, 31), [0, 0]);
  assert.deepEqual(regionLabelOffset({ x: 484, y: 420 }, { x: 484, y: 420 }, 0, 0), [0, 0]);
});
