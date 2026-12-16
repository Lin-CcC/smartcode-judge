# -*- coding: utf-8 -*-
"""专项 E2E：学生「运行样例」只跑公开用例、结果落自测表、不产生提交记录。

入口仍是 POST/GET /scj/submission/sample；sink 已从 15 分钟 Redis 缓存
换成 scj_selftest_run（actorRole=student、caseScope=sample），
因此同一次运行还能通过 GET /scj/selftest/{runId} 回看。
"""
import json
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
TOKENS = json.load(open(".local/tokens.json", encoding="utf-8"))["tokens"]
teacher = TOKENS["teacher"]
student = TOKENS["student"]
tag = datetime.now().strftime("%H%M%S")
results = []


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as resp:
            return resp.status, json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {"raw": raw[:300]}


def step(name, cond, detail):
    results.append({"step": name, "ok": bool(cond)})
    print(("[PASS] " if cond else "[FAIL] ") + name + " :: " + str(detail)[:300])
    if not cond:
        print("SAMPLE_E2E_RESULT: %d/%d" % (sum(1 for r in results if r["ok"]), len(results)))
        raise SystemExit(1)


def poll(run_id, timeout=60):
    deadline = time.time() + timeout
    while time.time() < deadline:
        _, r = call("GET", "/scj/submission/sample/" + run_id, token=student)
        data = r.get("data") or {}
        if data.get("status") == "finished":
            return data
        time.sleep(1)
    return {"status": "timeout"}


def main():
    _, r = call("POST", "/scj/course", {"code": "SMP-" + tag, "name": "样例自测验证课程", "term": "2026秋"}, teacher)
    step("teacher creates course", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/course/my", token=teacher)
    course = next((c for c in r["data"] if c["code"] == "SMP-" + tag), None)
    step("course listed", course is not None, course and course.get("id"))

    _, r = call("POST", "/scj/class", {"courseId": course["id"], "name": "样例班", "joinCode": "SMPC-" + tag}, teacher)
    step("teacher creates class", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/class/list?courseId=%s" % course["id"], token=teacher)
    clazz = next((c for c in r["data"] if c["joinCode"] == "SMPC-" + tag), None)
    step("class listed", clazz is not None, clazz and clazz.get("id"))
    _, r = call("POST", "/scj/class/join", {"joinCode": "SMPC-" + tag}, student)
    step("student joins class by code", r.get("code") == 200, r.get("msg"))

    _, r = call("POST", "/scj/problem", {
        "courseId": course["id"], "title": "样例自测 A+B",
        "difficulty": 1, "statementMd": "输入两个整数，输出和。",
        "inputSpec": "a b", "outputSpec": "a+b", "sampleJson": "[]",
        "languages": "python", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "cases": [
            {"inputData": "1 2\n", "expectedOutput": "3\n", "score": 50, "sortNo": 1, "sampleFlag": "Y"},
            {"inputData": "10 20\n", "expectedOutput": "30\n", "score": 50, "sortNo": 2, "sampleFlag": "N"},
        ]}, teacher)
    step("problem with 1 sample + 1 hidden case created", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/problem/list?courseId=%s" % course["id"], token=teacher)
    problem = next((p for p in r["rows"] if p["title"] == "样例自测 A+B"), None)
    step("problem listed", problem is not None, problem and problem.get("id"))
    _, r = call("POST", "/scj/problem/%s/publish" % problem["id"], {}, teacher)
    step("problem published", r.get("code") == 200, r.get("msg"))

    start = (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S")
    end = (datetime.now() + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S")
    _, r = call("POST", "/scj/activity", {
        "courseId": course["id"], "classId": clazz["id"], "title": "样例自测练习 " + tag,
        "kind": "practice", "startAt": start, "endAt": end, "durationMin": 60,
        "problems": [{"problemId": problem["id"], "score": 100, "sortNo": 1}]}, teacher)
    step("activity created", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/activity/list?courseId=%s" % course["id"], token=teacher)
    activity = next((a for a in r["rows"] if a["title"] == "样例自测练习 " + tag), None)
    _, r = call("POST", "/scj/activity/%s/publish" % activity["id"], {}, teacher)
    step("activity published", r.get("code") == 200, r.get("msg"))

    _, r = call("POST", "/scj/activity/%s/start" % activity["id"], {}, student)
    attempt = r.get("data") or {}
    step("student starts attempt", r.get("code") == 200 and attempt.get("id"), r.get("msg"))
    _, r = call("GET", "/scj/submission/list?attemptId=%s" % attempt["id"], token=student)
    before = len(r.get("data") or [])
    step("no submission before sample", before == 0, before)

    _, r = call("POST", "/scj/submission/sample", {
        "attemptId": attempt["id"], "problemId": problem["id"], "language": "python",
        "sourceCode": "a, b = map(int, input().split())\nprint(a + b)\n"}, student)
    run_id = (r.get("data") or {}).get("runId")
    step("sample run accepted", r.get("code") == 200 and run_id, r.get("msg") or run_id)
    step("sample run id is the persisted selftest id", str(run_id).isdigit(), run_id)
    ac = poll(run_id)
    step("sample run finished", ac.get("status") == "finished", ac.get("status"))
    step("sample verdict AC", ac.get("verdict") == "AC", ac.get("verdict"))
    cases = ac.get("cases") or []
    step("only public sample case executed (1)", len(cases) == 1, len(cases))
    step("sample case AC with own output", cases and cases[0].get("verdict") == "AC"
         and "3" in str(cases[0].get("output")), cases and cases[0])
    step("sample reports real memoryKb (>0)", cases and (cases[0].get("memoryKb") or 0) > 0,
         cases and cases[0].get("memoryKb"))

    _, r = call("GET", "/scj/selftest/%s" % run_id, token=student)
    detail = r.get("data") or {}
    step("same run readable as persistent selftest",
         r.get("code") == 200 and detail.get("actorRole") == "student"
         and detail.get("caseScope") == "sample" and len(detail.get("cases") or []) == 1,
         {k: detail.get(k) for k in ("actorRole", "caseScope", "status", "verdict")})
    _, r = call("GET", "/scj/selftest/%s" % run_id, token=teacher)
    step("teacher cannot read a student's sample run", r.get("code") != 200, r.get("msg"))

    _, r = call("POST", "/scj/submission/sample", {
        "attemptId": attempt["id"], "problemId": problem["id"], "language": "python",
        "sourceCode": "print(2)\n"}, student)
    wa = poll(((r.get("data") or {}).get("runId")))
    step("wrong answer judged WA", wa.get("verdict") == "WA", wa.get("verdict"))
    step("WA returns actual output for self-check",
         "2" in str((wa.get("cases") or [{}])[0].get("output")), (wa.get("cases") or [{}])[0])

    _, r = call("GET", "/scj/submission/list?attemptId=%s" % attempt["id"], token=student)
    after = len(r.get("data") or [])
    step("sample run creates no submission", after == before, after)

    _, r = call("POST", "/scj/submission/sample", {
        "attemptId": attempt["id"], "problemId": 999999999, "language": "python", "sourceCode": "print(1)"}, student)
    step("problem outside activity rejected", r.get("code") != 200, r.get("msg"))

    _, r = call("POST", "/scj/submission/sample", {
        "attemptId": attempt["id"], "problemId": problem["id"], "language": "java", "sourceCode": "class A{}"}, student)
    step("unsupported language rejected", r.get("code") != 200, r.get("msg"))

    _, r = call("POST", "/scj/submission/sample", {"attemptId": attempt["id"], "problemId": problem["id"]}, student)
    step("empty source rejected", r.get("code") != 200, r.get("msg"))

    _, r = call("GET", "/scj/submission/sample/not-a-run-id", token=student)
    step("malformed run id rejected", r.get("code") != 200, r.get("msg"))

    _, r = call("POST", "/scj/activity/attempt/%s/submit" % attempt["id"], {}, student)
    step("attempt finished", r.get("code") == 200, r.get("msg"))

    passed = sum(1 for x in results if x["ok"])
    print("SAMPLE_E2E_RESULT: %d/%d" % (passed, len(results)))


if __name__ == "__main__":
    main()
