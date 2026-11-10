"""AI 문서 분석 연결 단계: 동시에 보내도 묶음 순서대로 모으고, 실패 · 범위 밖 연결을 따로 센다"""
import json
import threading
import time

import pytest

from app.renewal_docai import analyze
from app.renewal_docai.engine.pdf_models import Indicator


def ind(i):
    return Indicator(id=i, framework="TNFD", code=f"C{i}", name=f"항목{i}", requirements="", inputType="text", siteScoped=False)


FACTS = [{"page": 1, "quote": f"사실{k}"} for k in range(4)]


def fake_calls(monkeypatch, answer):
    """묶음마다 answer(항목 id 목록) → links 또는 예외. 늦게 끝나는 묶음을 섞어 순서가 바뀌어도 결과가 같아야 한다"""
    seen = []
    lock = threading.Lock()

    def call(instructions, content, name, schema, max_tokens, usage):
        ids = [d["id"] for d in json.loads(content[0]["text"])["indicators"]]
        with lock:
            usage.calls += 1
            seen.append(ids)
        time.sleep(0.05 if ids[0] == 1 else 0)          # 첫 묶음을 가장 늦게 끝낸다
        return answer(ids)

    monkeypatch.setattr(analyze, "call_gms", call)
    return seen


def test_groups_run_together_and_merge_in_group_order(monkeypatch):
    seen = fake_calls(monkeypatch, lambda ids: {"links": [{"factIndex": ids[0] % 4, "indicatorId": i, "reason": "", "reviewNotes": []} for i in ids]})
    usage, failures = analyze.Usage(), []
    links = analyze._link_groups(FACTS, [[ind(1), ind(2)], [ind(3)], [ind(4)]], usage, failures)
    assert [ln["indicatorId"] for ln in links] == [1, 2, 3, 4]
    assert usage.calls == 3 and len(seen) == 3 and failures == []


def test_failed_group_is_recorded_and_out_of_group_link_rejected(monkeypatch):
    def answer(ids):
        if ids == [3]:
            raise analyze.E.AnalysisError("ANALYSIS_TIMEOUT")
        return {"links": [{"factIndex": 0, "indicatorId": 99, "reason": "", "reviewNotes": []},
                          {"factIndex": 9, "indicatorId": ids[0], "reason": "", "reviewNotes": []},
                          {"factIndex": 1, "indicatorId": ids[0], "reason": "", "reviewNotes": []}]}
    fake_calls(monkeypatch, answer)
    failures = []
    links = analyze._link_groups(FACTS, [[ind(1)], [ind(3)]], analyze.Usage(), failures)
    assert [(ln["indicatorId"], ln["factIndex"]) for ln in links] == [(1, 1)]
    assert {"code": "ANALYSIS_TIMEOUT", "indicatorIds": [3]} in failures
    assert sum(1 for f in failures if f.get("rejected")) == 2


def test_run_level_error_still_stops_the_unit(monkeypatch):
    def answer(ids):
        raise analyze.E.AnalysisError("UPSTREAM_REJECTED")
    fake_calls(monkeypatch, answer)
    with pytest.raises(analyze.E.AnalysisError):
        analyze._link_groups(FACTS, [[ind(1)], [ind(2)]], analyze.Usage(), [])


def test_contested_recheck_sends_only_group_mates_facts(monkeypatch):
    """묶음에서 한쪽에만 붙은 사실은, 다른 항목에게 그 사실들만 보내 다시 묻는다(원래 번호 그대로)"""
    sent = []

    def call(instructions, content, name, schema, max_tokens, usage):
        body = json.loads(content[0]["text"])
        ids = [d["id"] for d in body["indicators"]]
        sent.append((ids, [f["factIndex"] for f in body["facts"]]))
        if ids == [1, 2, 3]:      # 묶음 호출: 1번에 사실 0 · 2, 2번에 사실 2
            return {"links": [{"factIndex": 0, "indicatorId": 1, "reason": "", "reviewNotes": []},
                              {"factIndex": 2, "indicatorId": 1, "reason": "", "reviewNotes": []},
                              {"factIndex": 2, "indicatorId": 2, "reason": "", "reviewNotes": []}]}
        if ids == [2]:            # 다시 묻기: 1번에만 붙은 사실 0 이 2번에도 맞다
            return {"links": [{"factIndex": 0, "indicatorId": 2, "reason": "", "reviewNotes": []}]}
        return {"links": []}

    monkeypatch.setattr(analyze, "call_gms", call)
    links = analyze.link_facts(FACTS, [ind(1), ind(2), ind(3)], analyze.Usage(), [])
    asked = dict((tuple(i), f) for i, f in sent)
    assert asked[(2,)] == [0]                      # 2번에는 1번에만 붙은 사실 0 만
    assert asked[(3,)] == [0, 1, 2, 3]             # 한 건도 없는 3번은 사실 전체로
    assert (1,) not in asked                       # 1번은 다른 항목에만 붙은 사실이 없어 다시 묻지 않는다
    assert sorted((ln["indicatorId"], ln["factIndex"]) for ln in links) == [(1, 0), (1, 2), (2, 0), (2, 2)]
