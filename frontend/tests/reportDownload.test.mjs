import test from 'node:test';
import assert from 'node:assert/strict';
import { downloadReportSnapshot } from '../src/lib/reportDownload.ts';

const snapshot = { id: 7, status: 'DONE', downloadUrl: '/api/v1/report/exports/7/file', fileName: 'Terre_TNFD.pdf', framework: 'TNFD', format: 'PDF' };

test('완료된 내보내기는 인증 쿠키로 파일을 받고 서버 파일명으로 한 번 내려받는다', async () => {
  const original = { fetch: globalThis.fetch, document: globalThis.document, create: URL.createObjectURL, revoke: URL.revokeObjectURL, timer: globalThis.setTimeout };
  const calls = [];
  const link = { click: () => calls.push('click'), remove: () => calls.push('remove') };
  globalThis.fetch = async (url, options) => { calls.push([url, options]); return new Response(new Blob(['%PDF-file'], { type: 'application/pdf' })); };
  globalThis.document = { createElement: () => link, body: { appendChild: value => assert.equal(value, link) } };
  URL.createObjectURL = () => 'blob:report-test';
  URL.revokeObjectURL = () => {};
  globalThis.setTimeout = callback => { callback(); return 0; };
  try {
    await downloadReportSnapshot(snapshot);
    assert.deepEqual(calls[0], [snapshot.downloadUrl, { credentials: 'include' }]);
    assert.equal(link.download, snapshot.fileName);
    assert.equal(link.href, 'blob:report-test');
    assert.equal(calls.filter(value => value === 'click').length, 1);
  } finally {
    globalThis.fetch = original.fetch; globalThis.document = original.document;
    URL.createObjectURL = original.create; URL.revokeObjectURL = original.revoke; globalThis.setTimeout = original.timer;
  }
});

test('미완료·파일 주소 없는 작업은 내려받기를 시작하지 않는다', async () => {
  await assert.rejects(downloadReportSnapshot({ ...snapshot, status: 'RUNNING' }));
  await assert.rejects(downloadReportSnapshot({ ...snapshot, downloadUrl: null }));
});

test('HTTP 오류·로그인 HTML·오류 JSON·빈 파일은 성공한 다운로드로 처리하지 않는다', async () => {
  const original = globalThis.fetch;
  try {
    for (const response of [new Response('denied', { status: 403 }), new Response('<html/>', { headers: { 'content-type': 'text/html' } }), new Response('{}', { headers: { 'content-type': 'application/json' } }), new Response(new Blob([]))]) {
      globalThis.fetch = async () => response;
      await assert.rejects(downloadReportSnapshot(snapshot));
    }
  } finally { globalThis.fetch = original; }
});

test('파일 응답 전에 화면을 떠났으면 자동 다운로드를 시작하지 않는다', async () => {
  const original = globalThis.fetch;
  globalThis.fetch = async () => new Response(new Blob(['%PDF-file'], { type: 'application/pdf' }));
  try { await downloadReportSnapshot(snapshot, () => false); }
  finally { globalThis.fetch = original; }
});
