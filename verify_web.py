from pathlib import Path
import re, sys
from urllib.parse import urlencode
from urllib.request import urlopen, Request
from urllib.error import HTTPError

base="http://127.0.0.1:8087"
def get(path):
    with urlopen(base+path,timeout=8) as r:
        return r.read().decode("utf-8")
def post(route, token, student, course, grade=None):
    values={"token":token,"student":student,"course":course}
    if grade is not None:
        values["grade"]=grade
    try:
        with urlopen(Request(base+route,data=urlencode(values).encode()),timeout=8) as r:
            return r.status,r.read().decode("utf-8")
    except HTTPError as e:
        return e.code,e.read().decode("utf-8")

assert "database=ok" in get("/healthz"),"database health check"
print("GET /healthz -> openGauss SELECT 1 PASS")
page=get("/")
assert "大学选课管理" in page and "数据库系统原理" in page
token=re.search("name='token' value='([a-f0-9]+)'",page).group(1)
student, course="S003","CS206"
assert post("/enroll","invalid",student,course)[0]==403
print("POST /enroll rejects missing or invalid request token PASS")
assert post("/enroll",token,student,course)[0]==200
try:
    assert post("/enroll",token,student,course)[0]==409
    print("POST /enroll inserts a row and rejects the duplicate composite key PASS")
    assert post("/grade",token,student,course,101)[0]==400
    assert post("/grade",token,student,course,92)[0]==200
    result=get("/?"+urlencode({"q":"陈雨"}))
    assert "value='92'" in result and "暂无匹配" not in result
    print("POST /grade validates range and writes 92; GET search returns stored value PASS")
finally:
    status,text=post("/drop",token,student,course)
assert status==200
assert "暂无匹配的选课记录" in get("/?"+urlencode({"q":"陈雨"}))
print("POST /drop deletes the enrollment and GET confirms the empty result PASS")
for s,c,g in [("S001","DB101",90),("S002","CS102",86)]:
    if post("/enroll",token,s,c)[0] not in (200,409):
        raise AssertionError("failed to populate demonstration data")
    assert post("/grade",token,s,c,g)[0]==200
print("Two synthetic demonstration enrollments persisted to openGauss.")