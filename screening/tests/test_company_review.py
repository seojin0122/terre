import json
import pytest
from app import company_review as review
from app.config import Settings


def request(sources=None,coverage=True):
    return review.ReviewRequest(periodStart="2026-01-01",periodEnd="2026-12-31",coverageComplete=coverage,items=[dict(
        indicator=dict(id=71,framework="TEST",code="A",name="Water treatment",requirements="Annual site evidence",inputType="file",siteScoped=True),
        evidenceRule="corp",siteId=9,siteName="Site A",sources=sources or [])])


def source(ref="evidence:1",**changes):
    return dict(ref=ref,kind="REGISTERED_EVIDENCE",content="Existing evidence",current=True,verification="PREDICTED",
                siteId=9,state="DOCUMENTED",indicatorId=71,direct=True,**changes)


def finding(**changes):
    f=dict(indicatorId=71,siteId=9,assessment="SUPPORT_FOUND",summary="Registered evidence",missingFacts=[],sourceRefs=["evidence:1"],task=None)
    f.update(changes)
    return f


@pytest.fixture
def settings(tmp_path):
    return Settings("api",tmp_path,"https://gms.ssafy.io/gmsapi/api.openai.com/v1","fixture-key","gpt-6-luna")


def run(monkeypatch,settings,req,items):
    monkeypatch.setattr(review,"response_json",lambda payload,s: json.dumps(dict(items=items)))
    return review.review_company(req,settings)


def test_other_materials_are_retained_and_scoped_in_prompt(monkeypatch,settings):
    sources=[source(),{**source(),"ref":"pdf:UPLOAD:22#0:0","kind":"PDF_CANDIDATE","siteId":None,
                       "content":"Date/site unknown photograph","verification":"VISUAL_UNVERIFIED"},
             {**source(),"ref":"report:4","current":False,"kind":"PAST_REPORT","direct":False}]
    def reply(payload,s):
        req=json.loads(payload["input"])
        assert len(req["items"][0]["sources"])==3
        assert req["periodStart"]=="2026-01-01" and req["items"][0]["siteId"]==9
        assert "VISUAL_UNVERIFIED" in payload["instructions"] and "NOT_MEASURABLE" in payload["instructions"]
        assert payload["model"]=="gpt-6-luna" and payload["store"] is False
        return json.dumps(dict(items=[finding()]))
    monkeypatch.setattr(review,"response_json",reply)
    assert review.review_company(request(sources),settings).items[0].assessment=="SUPPORT_FOUND"


@pytest.mark.parametrize("items,code",[
    ([],"INVALID_REVIEW_OUTPUT"),
    ([finding(indicatorId=99)],"INVALID_REVIEW_OUTPUT"),
    ([finding(siteId=8)],"INVALID_REVIEW_OUTPUT"),
    ([finding(),finding()],"INVALID_REVIEW_OUTPUT"),
    ([finding(sourceRefs=["other-company:1"])],"UNGROUNDED_REVIEW"),
    ([finding(sourceRefs=[])],"UNGROUNDED_REVIEW"),
])
def test_no_omitted_items_or_invented_sources(monkeypatch,settings,items,code):
    result=run(monkeypatch,settings,request([source()]),items)
    assert result.errorCode==code and result.items==[]


@pytest.mark.parametrize("kind,state",[("REGISTERED_EVIDENCE","DOCUMENTED"),("EXPLANATION","NOT_MEASURABLE"),("EXPLANATION","ESTIMATE"),("EXPLANATION","NOT_MATERIAL")])
def test_existing_evidence_or_plan_is_not_ignored(monkeypatch,settings,kind,state):
    result=run(monkeypatch,settings,request([{**source(),"kind":kind,"state":state}]),[finding(assessment="NOT_FOUND",sourceRefs=[])])
    assert result.items[0].assessment=="UNCLEAR" and result.items[0].task.kind=="VERIFY_EVIDENCE"


def test_unread_files_are_not_no_materials(monkeypatch,settings):
    result=run(monkeypatch,settings,request(coverage=False),[finding(assessment="NOT_FOUND",sourceRefs=[])])
    assert result.items[0].assessment=="UNCLEAR" and result.items[0].task.kind=="UPDATE_ANALYSIS"


def test_limits_and_model_failure_are_not_empty_success(monkeypatch,settings):
    def fail(*args): raise review.AnalysisError("MODEL_TIMEOUT")
    monkeypatch.setattr(review,"response_json",fail)
    assert review.review_company(request(),settings).errorCode=="MODEL_TIMEOUT"
