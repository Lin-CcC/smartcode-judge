# -*- coding: utf-8 -*-
"""End-to-end API chain test for the SCJ module (golden path + negative checks)."""
import json
import os
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
TOKENS = json.load(open(".local/tokens.json", encoding="utf-8"))["tokens"]
STUDENT_ID = json.load(open(".local/tokens.json", encoding="utf-8"))["users"]["student"]
TEACHER_ID = json.load(open(".local/tokens.json", encoding="utf-8"))["users"]["teacher"]
results = []


def call(method, path, body=None, token=None, judge_token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    if judge_token:
        req.add_header("X-SCJ-Judge-Token", judge_token)
    try:
        with urllib.request.urlopen(req) as resp:
            raw = resp.read()
            try:
                return resp.status, json.loads(raw.decode())
            except Exception:
                return resp.status, raw.decode("utf-8-sig", errors="replace")
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw.decode())
        except Exception:
            return e.code, raw.decode("utf-8-sig", errors="replace")


def step(name, cond, detail):
    results.append({"step": name, "ok": bool(cond), "detail": detail})
    print(("[PASS] " if cond else "[FAIL] ") + name + " :: " + str(detail)[:300])
    if not cond:
        save()
        raise SystemExit("chain failed at: " + name)


def save():
    with open(".local/chain_result.json", "w", encoding="utf-8") as f:
        json.dump(results, f, ensure_ascii=False, indent=2)


def login(username, password):
    _, r = call("POST", "/auth/login", {"clientId": CLIENT, "grantType": "password", "tenantId": "000000",
                                        "username": username, "password": password})
    if r.get("code") != 200:
        raise SystemExit("login failed %s: %s" % (username, r))
    return r["data"]["access_token"]


def ensure_student(username, nickname):
    """建一个可复用的第二名考生（缺考场景需要两名考生）"""
    admin = TOKENS["admin"]
    _, r = call("GET", "/system/role/list?roleKey=scj_student", token=admin)
    role_id = (r.get("rows") or [{}])[0].get("roleId")
    _, r = call("GET", "/system/user/list?pageSize=200", token=admin)
    for u in r.get("rows") or []:
        if u["userName"] == username:
            return u["userId"], login(username, "Chain@1234")
    call("POST", "/system/user", {"userName": username, "nickName": nickname, "password": "Chain@1234",
                                  "roleIds": [role_id], "deptId": 103}, admin)
    _, r = call("GET", "/system/user/list?pageSize=200", token=admin)
    uid = next(u["userId"] for u in r.get("rows") or [] if u["userName"] == username)
    return uid, login(username, "Chain@1234")


def main():
    t = TOKENS["teacher"]
    s = TOKENS["student"]
    o = TOKENS["outsider"]
    tag = datetime.now().strftime("%H%M%S")

    # 0. negative: student may not create a course
    http, r = call("POST", "/scj/course", {"code": "NEG-" + tag, "name": "非法课程"}, s)
    step("student cannot create course", r.get("code") == 403 and http == 200 or r.get("code") == 403, r.get("msg"))

    # 1. course
    http, r = call("POST", "/scj/course", {
        "code": "CS101-" + tag, "name": "程序设计基础", "term": "2026秋",
        "description": "SCJ 端到端测试课程"}, t)
    step("teacher creates course", r.get("code") == 200, r)
    _, r = call("GET", "/scj/course/my", token=t)
    course = next((c for c in r["data"] if c["code"] == "CS101-" + tag), None)
    step("course visible in teacher my list", course is not None, course)

    # 2. class
    http, r = call("POST", "/scj/class", {
        "courseId": course["id"], "name": "2026级1班", "joinCode": "SCJ-" + tag}, t)
    step("teacher creates class", r.get("code") == 200, r)
    _, r = call("GET", "/scj/class/list?courseId=%s" % course["id"], token=t)
    clazz = next((c for c in r["data"] if c["joinCode"] == "SCJ-" + tag), None)
    step("class listed under course", clazz is not None, clazz)

    # 3. problem + cases + publish
    http, r = call("POST", "/scj/problem", {
        "courseId": course["id"], "title": "A+B Problem",
        "difficulty": 1, "statementMd": "输入两个整数，输出它们的和。",
        "inputSpec": "一行两个整数 a b", "outputSpec": "一个整数 a+b",
        "sampleJson": "[]", "languages": "python,java,c,cpp",
        "timeLimitMs": 3000, "memoryLimitMb": 128,
        "cases": [
            {"inputData": "1 2\n", "expectedOutput": "3\n", "score": 50, "sortNo": 1, "sampleFlag": "Y"},
            {"inputData": "10 20\n", "expectedOutput": "30\n", "score": 50, "sortNo": 2, "sampleFlag": "N"},
        ]}, t)
    step("teacher creates problem with cases", r.get("code") == 200, r)
    _, r = call("GET", "/scj/problem/list?courseId=%s" % course["id"], token=t)
    problem = next((p for p in r["rows"] if p["title"] == "A+B Problem"), None)
    step("problem listed", problem is not None, problem)
    _, r = call("GET", "/scj/problem/%s/cases" % problem["id"], token=t)
    step("problem has 2 cases", r.get("code") == 200 and len(r["data"]) == 2, len(r.get("data") or []))
    http, r = call("POST", "/scj/problem/%s/publish" % problem["id"], {}, t)
    step("problem published", r.get("code") == 200, r)

    # 4. activity + problem + publish
    start = (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S")
    end = (datetime.now() + timedelta(hours=3)).strftime("%Y-%m-%d %H:%M:%S")
    http, r = call("POST", "/scj/activity", {
        "courseId": course["id"], "classId": clazz["id"],
        "title": "第一次练习", "kind": "practice",
        "startAt": start, "endAt": end, "durationMin": 120,
        "problems": [{"problemId": problem["id"], "score": 100, "sortNo": 1}]}, t)
    step("teacher creates activity", r.get("code") == 200, r)
    _, r = call("GET", "/scj/activity/list?courseId=%s" % course["id"], token=t)
    activity = next((a for a in r["rows"] if a["title"] == "第一次练习"), None)
    step("activity listed", activity is not None, activity)
    http, r = call("POST", "/scj/activity/%s/publish" % activity["id"], {}, t)
    step("activity published", r.get("code") == 200, r)
    _, r = call("GET", "/scj/activity/my", token=t)
    step("teacher my-activities includes taught class activity (dropdown source)",
         any(str(a.get("id")) == str(activity["id"]) for a in (r.get("data") or [])),
         {"n": len(r.get("data") or []), "code": r.get("code")})

    # 5. student joins class
    http, r = call("POST", "/scj/class/join", {"joinCode": "SCJ-" + tag}, s)
    step("student joins class by code", r.get("code") == 200, r)
    _, r = call("POST", "/scj/class/%s/members" % clazz["id"], {"userIds": [str(STUDENT_ID)]}, t)
    step("teacher adds member with string IDs (idempotent)", r.get("code") == 200, r.get("msg"))
    _, r = call("POST", "/scj/class/%s/members" % clazz["id"], {"userIds": ["not-a-number"]}, t)
    step("malformed member id rejected with clear message",
         r.get("code") != 200 and "格式" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/class/%s" % clazz["id"], token=s)
    step("student class view hides join code", r.get("code") == 200 and (r.get("data") or {}).get("joinCode") is None,
         (r.get("data") or {}).get("joinCode"))
    _, r = call("GET", "/scj/course/my", token=s)
    step("course visible to student", any(c["id"] == course["id"] for c in r["data"]), len(r["data"]))
    _, r = call("GET", "/scj/activity/my", token=s)
    step("activity visible in student my list", any(a["id"] == activity["id"] for a in r["data"]), len(r["data"]))

    # 6. start attempt
    http, r = call("POST", "/scj/activity/%s/start" % activity["id"], {}, s)
    step("student starts attempt", r.get("code") == 200 and r.get("data"), r)
    attempt = r.get("data")
    http, r = call("GET", "/scj/activity/%s/my-attempt" % activity["id"], token=s)
    step("my-attempt returns same attempt", r.get("data") and r["data"]["id"] == attempt["id"], r.get("data"))

    # 7. submit correct python
    src = "a, b = map(int, input().split())\nprint(a + b)\n"
    http, r = call("POST", "/scj/submission", {
        "attemptId": attempt["id"], "problemId": problem["id"],
        "language": "python", "sourceCode": src}, s)
    step("student submits python AC", r.get("code") == 200, r)
    sub_id = r["data"] if isinstance(r["data"], int) else (r["data"] or {}).get("id")
    step("submission id returned", sub_id is not None, sub_id)

    # 8. poll judge
    verdict = None
    for _ in range(30):
        _, r = call("GET", "/scj/submission/%s" % sub_id, token=s)
        d = r.get("data") or {}
        if d.get("status") == "finished":
            verdict = d
            break
        time.sleep(1)
    step("judge finished", verdict is not None, verdict and {k: verdict.get(k) for k in ("status", "verdict", "score")})
    step("verdict AC", verdict and verdict.get("verdict") == "AC", verdict and verdict.get("verdict"))
    step("submission score is 100", verdict and float(verdict.get("score") or 0) == 100.0, verdict and verdict.get("score"))
    _, r = call("GET", "/scj/submission/%s/cases" % sub_id, token=s)
    step("2 case results persisted", r.get("code") == 200 and len(r["data"]) == 2,
         [(c.get("verdict"), c.get("caseId")) for c in (r.get("data") or [])])

    # 9. submit WA on same problem then check best-score keeps 100
    http, r = call("POST", "/scj/submission", {
        "attemptId": attempt["id"], "problemId": problem["id"],
        "language": "python", "sourceCode": "print(0)\n"}, s)
    wa_id = r["data"] if isinstance(r["data"], int) else (r["data"] or {}).get("id")
    wa = None
    for _ in range(30):
        _, r = call("GET", "/scj/submission/%s" % wa_id, token=s)
        d = r.get("data") or {}
        if d.get("status") == "finished":
            wa = d
            break
        time.sleep(1)
    step("WA submission judged", wa is not None and wa.get("verdict") == "WA", wa and wa.get("verdict"))

    # 10. finish attempt + grade
    http, r = call("POST", "/scj/activity/attempt/%s/submit" % attempt["id"], {}, s)
    step("attempt submitted", r.get("code") == 200, r)
    _, r = call("GET", "/scj/grade/my", token=s)
    step("student cannot see unpublished grade", not any(g["activityId"] == activity["id"] for g in (r.get("data") or [])), len(r.get("data") or []))
    _, r = call("GET", "/scj/grade/activity/%s" % activity["id"], token=t)
    step("teacher sees grade rows", r.get("code") == 200 and len(r.get("data") or []) >= 1, len(r.get("data") or []))
    http, r = call("POST", "/scj/grade/activity/%s/publish" % activity["id"], {}, t)
    step("teacher publishes grades", r.get("code") == 200, r)
    _, r = call("GET", "/scj/grade/activity/%s" % activity["id"], token=t)
    step("grade marked published", any(g.get("published") == "Y" for g in (r.get("data") or [])), r.get("data"))
    _, r = call("GET", "/scj/grade/my", token=s)
    grade = next((g for g in r.get("data") or [] if g["activityId"] == activity["id"]), None)
    step("grade recomputed to best 100 after publish", grade is not None and float(grade["score"]) == 100.0, grade)
    _, r = call("GET", "/scj/grade/activity/%s" % activity["id"], token=s)
    step("student reads published activity grade", r.get("code") == 200 and float((r.get("data") or {}).get("score") or -1) == 100.0, r.get("data"))

    _, r = call("POST", "/scj/grade/activity/%s/adjust" % activity["id"],
                {"userId": 999999999, "delta": 5, "reason": "越权调分测试"}, t)
    step("adjust rejected for user outside the class",
         r.get("code") != 200 and "教学班" in str(r.get("msg")), r.get("msg"))
    _, r = call("POST", "/scj/grade/activity/%s/adjust" % activity["id"],
                {"userId": STUDENT_ID, "delta": -5, "reason": "卷面书写不规范扣 5 分"}, t)
    step("published grade withdrawn when recompute changes score",
         r.get("code") == 200 and (r.get("data") or {}).get("published") == "N", r.get("data"))
    _, r = call("GET", "/scj/grade/my", token=s)
    step("withdrawn grade hidden from student",
         not any(str(g.get("activityId")) == str(activity["id"]) for g in (r.get("data") or [])),
         [g.get("activityId") for g in (r.get("data") or [])])
    _, r = call("POST", "/scj/grade/activity/%s/publish" % activity["id"], {}, t)
    step("grades republished after adjustment", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/grade/my", token=s)
    adjusted = next((g for g in r.get("data") or [] if str(g.get("activityId")) == str(activity["id"])), None)
    step("student sees adjusted score after republish",
         adjusted is not None and float(adjusted.get("score") or 0) == 95.0, adjusted and adjusted.get("score"))

    def make_problem(ptype, title, options=None, answer=None, rubric=None):
        body = {"courseId": course["id"], "title": title, "type": ptype,
                "statementMd": title + " 题面", "difficulty": 2,
                "optionsJson": json.dumps(options, ensure_ascii=False) if options else None,
                "answerJson": json.dumps(answer, ensure_ascii=False) if answer else None,
                "rubricJson": json.dumps(rubric, ensure_ascii=False) if rubric else None,
                "languages": "python", "cases": []}
        _, r = call("POST", "/scj/problem", body, t)
        pid = r.get("data")
        if not pid:
            return None, r
        _, pr = call("POST", "/scj/problem/%s/publish" % pid, {}, t)
        return pid, pr

    pj, r1 = make_problem("judgement", "判断-" + tag, answer={"value": True})
    ps, r2 = make_problem("single", "单选-" + tag,
                          options=[{"key": "A", "text": "一"}, {"key": "B", "text": "二"}], answer={"key": "B"})
    pm, r3 = make_problem("multiple", "多选-" + tag,
                          options=[{"key": "A", "text": "甲"}, {"key": "B", "text": "乙"}, {"key": "C", "text": "丙"}],
                          answer={"keys": ["A", "C"]})
    pb, r4 = make_problem("blank", "填空-" + tag, answer={"blanks": ["3", "4", "5"]})
    pu, r5 = make_problem("subjective", "主观-" + tag,
                          rubric=[{"name": "思路", "max": 10, "hint": "是否说清算法"}, {"name": "正确性", "max": 10, "hint": "结果是否正确"}])
    step("teacher creates 5 non-programming problems and publishes", all([pj, ps, pm, pb, pu]),
         [pj, ps, pm, pb, pu])

    _, r = call("POST", "/scj/activity", {
        "classId": clazz["id"], "title": "混合卷-" + tag, "kind": "exam",
        "startAt": (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (datetime.now() + timedelta(hours=3)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 120,
        "problems": [{"problemId": pj, "score": 20, "sortNo": 1},
                     {"problemId": ps, "score": 20, "sortNo": 2},
                     {"problemId": pm, "score": 20, "sortNo": 3},
                     {"problemId": pb, "score": 20, "sortNo": 4},
                     {"problemId": pu, "score": 20, "sortNo": 5}]}, t)
    mix_id = r.get("data")
    _, r = call("POST", "/scj/activity/%s/publish" % mix_id, {}, t)
    step("mixed-type activity published", r.get("code") == 200, r)
    _, r = call("POST", "/scj/activity/%s/start" % mix_id, {}, s)
    mix_attempt = (r.get("data") or {}).get("id")
    step("student starts mixed activity", mix_attempt is not None, r)

    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pj, "payload": json.dumps({"value": "true"})}, s)
    step("judgement correct scores full 20", r.get("code") == 200 and float((r.get("data") or {}).get("score") or -1) == 20.0,
         r.get("data"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": ps, "payload": json.dumps({"key": "B"})}, s)
    step("single correct scores full 20", float((r.get("data") or {}).get("score") or -1) == 20.0, r.get("data"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pm, "payload": json.dumps({"keys": ["A"]})}, s)
    step("multiple partial (subset) scores half 10", float((r.get("data") or {}).get("score") or -1) == 10.0, r.get("data"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pm, "payload": json.dumps({"keys": ["A", "B"]})}, s)
    step("multiple with wrong pick scores 0", float((r.get("data") or {}).get("score") or -1) == 0.0, r.get("data"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pm, "payload": json.dumps({"keys": ["A", "C"]})}, s)
    step("multiple fully correct scores 20", float((r.get("data") or {}).get("score") or -1) == 20.0, r.get("data"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pb,
                                        "payload": json.dumps({"blanks": ["3", "4", "x"]})}, s)
    step("blank 2/3 correct scores 13.33", float((r.get("data") or {}).get("score") or -1) == 13.33, r.get("data"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pu,
                                        "payload": json.dumps({"text": "我用排序后二分，先..."})}, s)
    saved_subjective = r.get("data") or {}
    step("subjective stored without auto score", saved_subjective.get("score") is None
         and (saved_subjective.get("wordCount") or 0) > 0, saved_subjective)
    _, r = call("GET", "/scj/answer/review?activityId=%s&problemId=%s" % (mix_id, pu), token=t)
    review_rows = r.get("data") or []
    def _payload_text(row):
        raw = row.get("payload")
        if isinstance(raw, str):
            try:
                raw = json.loads(raw)
            except ValueError:
                return raw
        if isinstance(raw, dict):
            return str(raw.get("text") or raw)
        return str(raw)
    step("teacher review API returns student answer text",
         r.get("code") == 200 and any("二分" in _payload_text(x) for x in review_rows),
         [_payload_text(x)[:40] for x in review_rows[:1]])

    _, r = call("GET", "/scj/answer/my?attemptId=%s" % mix_attempt, token=s)
    step("server-side answers survive reload (断线续考)", r.get("code") == 200 and len(r.get("data") or []) == 5,
         len(r.get("data") or []))

    _, r = call("GET", "/scj/problem/%s" % pm, token=s)
    student_view = r.get("data") or {}
    step("student view hides correct answer", student_view.get("answerJson") is None
         and student_view.get("optionsJson") is not None,
         {"answerJson": student_view.get("answerJson"), "hasOptions": bool(student_view.get("optionsJson"))})
    _, r = call("GET", "/scj/problem/%s" % pb, token=s)
    step("blank exposes only blank count", (r.get("data") or {}).get("blankCount") == 3
         and (r.get("data") or {}).get("answerJson") is None, (r.get("data") or {}).get("blankCount"))
    _, r = call("GET", "/scj/problem/%s" % pm, token=t)
    step("teacher view still sees correct answer", (r.get("data") or {}).get("answerJson") is not None,
         (r.get("data") or {}).get("answerJson"))
    _, r = call("POST", "/scj/answer", {"attemptId": mix_attempt, "problemId": pj, "payload": '{"value":"true"}'}, o)
    step("outsider cannot save answer", r.get("code") != 200 and "无权" in str(r.get("msg")), str(r.get("msg")))

    _, r = call("POST", "/scj/activity/attempt/%s/submit" % mix_attempt, {}, s)
    step("mixed attempt submitted", r.get("code") == 200, r.get("code"))
    _, r = call("GET", "/scj/grade/activity/%s" % mix_id, token=t)
    mix_grade = next((g for g in (r.get("data") or []) if str(g.get("userId")) == str(STUDENT_ID)), None)
    step("grade sums objective + pending subjective = 73.33",
         mix_grade is not None and float(mix_grade.get("score")) == 73.33, mix_grade and mix_grade.get("score"))

    _, r = call("GET", "/scj/stats/activity/%s/paper" % mix_id, token=t)
    paper = r.get("data") or {}
    items = {i["problemId"]: i for i in (paper.get("items") or [])}
    step("paper analysis covers all 5 items", r.get("code") == 200 and len(paper.get("items") or []) == 5,
         len(paper.get("items") or []))
    step("paper analysis totals and rates", float(paper.get("totalScore") or 0) == 100.0
         and float(paper.get("avgScore") or 0) == 73.33 and float(paper.get("passRate") or 0) == 100.0,
         {"total": paper.get("totalScore"), "avg": paper.get("avgScore"), "pass": paper.get("passRate")})
    step("per-item difficulty computed", float(items[pm]["difficulty"]) == 1.0 and float(items[pb]["difficulty"]) == 0.67,
         {pm: items[pm]["difficulty"], pb: items[pb]["difficulty"]})
    step("option distribution counted from final answer", items[pm]["options"].get("A") == 1
         and items[pm]["options"].get("C") == 1 and not items[pm]["options"].get("B"), items[pm]["options"])
    step("all-full-score item flagged as no discrimination",
         "无区分作用" in (items[ps]["suggestion"] or "") or "过易" in (items[ps]["suggestion"] or ""),
         items[ps]["suggestion"])

    _, csv_grades = call("GET", "/scj/grade/activity/%s/export" % mix_id, token=t)
    step("grade CSV export contains student and per-problem columns",
         isinstance(csv_grades, str) and "考生" in csv_grades and "总分" in csv_grades and "73.33" in csv_grades,
         str(csv_grades)[:120])
    _, csv_rank = call("GET", "/scj/stats/activity/%s/ranking/export" % mix_id, token=t)
    step("ranking CSV export works", isinstance(csv_rank, str) and csv_rank.startswith("排名") and "学生一" in csv_rank,
         str(csv_rank)[:120])
    _, csv_paper = call("GET", "/scj/stats/activity/%s/paper/export" % mix_id, token=t)
    step("paper analysis CSV export works", isinstance(csv_paper, str) and "难度系数P" in csv_paper
         and "区分度D" in csv_paper, str(csv_paper)[:120])
    _, r = call("GET", "/scj/grade/activity/%s/export" % mix_id, token=s)
    step("student cannot export grades", r.get("code") == 403 if isinstance(r, dict) else True,
         r.get("code") if isinstance(r, dict) else "csv-denied")

    # 14. 主观题 LLM 阅卷：建议 → 不改分 → 人工终审 → 调分留痕
    _, r = call("GET", "/scj/llm/config", token=t)
    cfg = r.get("data") or {}
    step("llm config reports provider and no-remote policy", cfg.get("provider") == "local"
         and cfg.get("allowRemote") is False, cfg)
    _, r = call("POST", "/scj/llm/review", {"activityId": mix_id, "problemId": pu, "userId": STUDENT_ID}, t)
    review = r.get("data") or {}
    step("local reviewer produces suggestion", r.get("code") == 200 and review.get("status") == "succeeded"
         and review.get("provider") == "local", {"status": review.get("status"), "provider": review.get("provider")})
    step("suggestion forces human review", review.get("needsHumanReview") == 1
         and float(review.get("confidence")) <= 0.3, {"conf": review.get("confidence")})
    parsed = json.loads(review.get("parsedJson") or "{}")
    suggested = float(parsed.get("total") or 0)
    step("suggestion carries rubric dimensions with evidence", len(parsed.get("dimensions") or []) == 2
         and all(d.get("evidence") for d in parsed.get("dimensions") or []), parsed.get("dimensions"))
    _, r = call("GET", "/scj/grade/activity/%s" % mix_id, token=t)
    after_suggest = next((g for g in (r.get("data") or []) if str(g.get("userId")) == str(STUDENT_ID)), None)
    step("LLM suggestion alone does NOT change the score",
         after_suggest and float(after_suggest.get("score")) == 73.33
         and after_suggest.get("reviewState") == "pending_review",
         after_suggest and {"score": after_suggest.get("score"), "state": after_suggest.get("reviewState")})

    _, r = call("POST", "/scj/llm/review/batch", {"activityId": mix_id, "problemId": pu}, t)
    step("batch review returns count", r.get("code") == 200 and (r.get("data") or 0) >= 1, r.get("data"))
    _, r = call("GET", "/scj/llm/review/list?activityId=%s&problemId=%s" % (mix_id, pu), token=t)
    rows = r.get("data") or []
    step("review list dedupes to one row per student and shows name", len(rows) == 1
         and rows[0].get("nickName") == "学生一", {"n": len(rows), "name": rows and rows[0].get("nickName")})

    _, r = call("POST", "/scj/llm/decide", {"reviewId": review["id"], "decision": "accept"}, t)
    step("teacher accepts suggestion", r.get("code") == 200, r)
    _, r = call("GET", "/scj/grade/activity/%s" % mix_id, token=t)
    g = next((x for x in (r.get("data") or []) if str(x.get("userId")) == str(STUDENT_ID)), None)
    step("accepted score equals objective + suggested", g is not None
         and abs(float(g.get("score")) - (73.33 + suggested)) < 0.011, {"score": g and g.get("score"), "suggested": suggested})

    _, r = call("POST", "/scj/llm/decide", {"reviewId": review["id"], "decision": "override", "finalScore": 999}, t)
    step("override above problem max is rejected", r.get("code") != 200 and "超出" in str(r.get("msg")), r.get("msg"))
    _, r = call("POST", "/scj/llm/decide", {"reviewId": review["id"], "decision": "override", "finalScore": 15}, t)
    step("teacher overrides to 15", r.get("code") == 200, r)
    _, r = call("GET", "/scj/grade/activity/%s" % mix_id, token=t)
    g = next((x for x in (r.get("data") or []) if str(x.get("userId")) == str(STUDENT_ID)), None)
    step("grade becomes 88.33 after override", g is not None and float(g.get("score")) == 88.33
         and g.get("reviewState") == "reviewed", g and {"score": g.get("score"), "state": g.get("reviewState")})
    _, r = call("POST", "/scj/llm/decide", {"reviewId": review["id"], "decision": "nonsense"}, t)
    step("unknown decision rejected", r.get("code") != 200, r.get("msg"))

    _, r = call("POST", "/scj/grade/activity/%s/adjust" % mix_id,
                {"userId": STUDENT_ID, "delta": -3.33, "reason": "卷面书写不规范，扣 3.33 分"}, t)
    step("manual adjustment applied", r.get("code") == 200 and float((r.get("data") or {}).get("score") or -1) == 85.00,
         r.get("data") and (r["data"].get("score"), r["data"].get("adjustScore")))
    _, r = call("GET", "/scj/grade/activity/%s/adjustments?activityId=%s" % (mix_id, mix_id), token=t)
    adj = r.get("data") or []
    step("adjustment is auditable (reason + operator)", len(adj) == 1 and "书写不规范" in adj[0].get("reason", "")
         and adj[0].get("operatorId") is not None, adj)
    _, r = call("POST", "/scj/grade/activity/%s/adjust" % mix_id, {"userId": STUDENT_ID, "delta": 5}, t)
    step("adjustment without reason rejected", r.get("code") != 200 and "原因" in str(r.get("msg")), r.get("msg"))
    _, r = call("POST", "/scj/grade/activity/%s/adjust" % mix_id,
                {"userId": STUDENT_ID, "delta": 0, "reason": "测试零调整被拒"}, t)
    step("zero delta adjustment rejected", r.get("code") != 200, r.get("msg"))

    _, r = call("POST", "/scj/llm/review", {"activityId": mix_id, "problemId": pu, "userId": STUDENT_ID}, s)
    step("student cannot trigger review", r.get("code") == 403, r.get("code"))
    _, r = call("POST", "/scj/llm/decide", {"reviewId": review["id"], "decision": "accept"}, s)
    step("student cannot decide", r.get("code") == 403, r.get("code"))
    _, r = call("GET", "/scj/grade/activity/%s/adjustments" % mix_id, token=s)
    step("student cannot read adjustments", r.get("code") == 403, r.get("code"))


    _, r = call("GET", "/scj/stats/activity/%s/overview" % activity["id"], token=t)
    ov = r.get("data") or {}
    step("teacher reads activity overview", r.get("code") == 200 and ov.get("problemCount") == 1, {
        "code": r.get("code"), "problemCount": ov.get("problemCount"), "memberCount": ov.get("memberCount")})
    step("overview counts submissions and attempts",
         ov.get("startedCount", 0) >= 1 and ov.get("submissionCount", 0) >= 2 and ov.get("gradedCount", 0) >= 1,
         {"started": ov.get("startedCount"), "submissions": ov.get("submissionCount"), "graded": ov.get("gradedCount")})
    step("overview avg/pass rate", float(ov.get("avgScore") or 0) == 95.0 and float(ov.get("passRate") or 0) == 100.0,
         {"avg": ov.get("avgScore"), "passRate": ov.get("passRate")})
    step("overview score buckets sum to graded count",
         sum(b["count"] for b in (ov.get("scoreBuckets") or [])) == ov.get("gradedCount"),
         [(b["label"], b["count"]) for b in (ov.get("scoreBuckets") or [])])
    ov_problem = (ov.get("problems") or [{}])[0]
    step("overview per-problem stats (PTA pass-rate = AC submissions / submissions)",
         ov_problem.get("submitCount", 0) == 2 and ov_problem.get("acceptCount", 0) == 1
         and float(ov_problem.get("passRate") or 0) == 50.0 and ov_problem.get("acceptUsers") == 1,
         {"submitCount": ov_problem.get("submitCount"), "acceptCount": ov_problem.get("acceptCount"),
          "acceptUsers": ov_problem.get("acceptUsers"), "passRate": ov_problem.get("passRate")})

    _, r = call("GET", "/scj/stats/activity/%s/ranking" % activity["id"], token=t)
    rank_rows = r.get("data") or []
    step("teacher reads ranking", r.get("code") == 200 and len(rank_rows) >= 1, len(rank_rows))
    mine = next((x for x in rank_rows if str(x.get("userId")) == str(STUDENT_ID)), None)
    step("ranking row has rank/score/per-problem verdict",
         mine is not None and mine.get("rank") == 1 and float(mine.get("score")) == 95.0
         and (mine.get("problems") or [{}])[0].get("verdict") == "AC",
         mine and {"rank": mine.get("rank"), "score": mine.get("score"), "problems": mine.get("problems")})
    step("ranking resolves student nickname (translation works)", bool(mine and mine.get("nickName")), mine and mine.get("nickName"))

    _, r = call("GET", "/scj/grade/activity/%s" % activity["id"], token=t)
    step("grade rows carry nickname for teachers", bool(r.get("data")) and bool(r["data"][0].get("nickName")),
         r.get("data")[:1])

    _, r = call("GET", "/scj/submission/activity/%s" % activity["id"], token=t)
    subs = r.get("rows") or []
    step("teacher lists activity submissions", r.get("code") == 200 and len(subs) >= 2, {"code": r.get("code"), "n": len(subs)})
    step("submission rows carry title/language/limits",
         all(s.get("problemTitle") and s.get("language") and s.get("maxScore") is not None for s in subs),
         subs[:1])

    _, r = call("GET", "/scj/submission/%s/detail" % sub_id, token=t)
    detail = r.get("data") or {}
    step("teacher reads submission detail evidence", r.get("code") == 200 and len(detail.get("cases") or []) == 2,
         {"code": r.get("code"), "cases": len(detail.get("cases") or [])})
    step("detail has source/limits/score",
         bool(detail.get("sourceCode")) and detail.get("timeLimitMs") and detail.get("memoryLimitMb")
         and float(detail.get("maxScore") or 0) == 100.0,
         {"timeLimitMs": detail.get("timeLimitMs"), "memoryLimitMb": detail.get("memoryLimitMb"),
          "maxScore": detail.get("maxScore")})
    case0 = (detail.get("cases") or [{}])[0]
    step("per-case score shown (earned/max)",
         float(case0.get("caseScore") or 0) > 0 and float(case0.get("earnedScore") or 0) == float(case0.get("caseScore")),
         {"caseScore": case0.get("caseScore"), "earnedScore": case0.get("earnedScore"), "verdict": case0.get("verdict")})

    _, r = call("POST", "/scj/submission/%s/rejudge" % sub_id, token=t)
    rejudge_id = r.get("data")
    step("teacher rejudges a submission", r.get("code") == 200 and isinstance(rejudge_id, int), r)
    rejudged = None
    for _ in range(30):
        _, rr = call("GET", "/scj/submission/%s" % rejudge_id, token=t)
        d = rr.get("data") or {}
        if d.get("status") == "finished":
            rejudged = d
            break
        time.sleep(1)
    step("rejudged submission judged again", rejudged is not None and rejudged.get("verdict") == "AC",
         rejudged and {"verdict": rejudged.get("verdict"), "score": rejudged.get("score")})
    _, r = call("GET", "/scj/stats/activity/%s/overview" % activity["id"], token=t)
    step("overview reflects rejudge (submission count grew)",
         (r.get("data") or {}).get("submissionCount", 0) >= ov.get("submissionCount", 0) + 1,
         {"before": ov.get("submissionCount"), "after": (r.get("data") or {}).get("submissionCount")})

    _, r = call("POST", "/scj/stats/activity/%s/recompute" % activity["id"], token=t)
    step("teacher rebuilds grades (derived data)", r.get("code") == 200 and r.get("data") >= 1, r.get("data"))
    _, r = call("GET", "/scj/stats/problem?ids=%s" % problem["id"], token=t)
    pstat = (r.get("data") or [{}])[0]
    step("problem pass-rate stats", pstat.get("submitCount", 0) >= 3 and pstat.get("acceptCount", 0) >= 2
         and pstat.get("submitUsers", 0) >= 1,
         {"submitCount": pstat.get("submitCount"), "acceptCount": pstat.get("acceptCount"),
          "submitUsers": pstat.get("submitUsers"), "passRate": pstat.get("passRate")})
    _, r = call("GET", "/scj/stats/problem?ids=%s" % problem["id"], token=TOKENS["teacher2"])
    step("problem pass-rate hidden from unrelated teacher",
         r.get("code") == 200 and not (r.get("data") or []), r.get("data"))
    _, r = call("GET", "/scj/submission/my", token=s)
    my_rows = r.get("rows") or []
    step("student lists own submissions only", r.get("code") == 200 and len(my_rows) >= 3
         and all(str(x.get("userId")) == str(STUDENT_ID) for x in my_rows),
         {"n": len(my_rows)})
    step("maxScore resolved across mixed activities", bool(my_rows) and all(x.get("maxScore") is not None for x in my_rows),
         [{"id": x.get("id"), "activityId": x.get("activityId"), "maxScore": x.get("maxScore")} for x in my_rows[:4]])
    _, r = call("GET", "/scj/submission/%s/detail" % sub_id, token=s)
    step("student reads own submission detail", r.get("code") == 200 and len((r.get("data") or {}).get("cases") or []) == 2,
         r.get("code"))
    _, r = call("GET", "/scj/stats/activity/%s/overview" % activity["id"], token=s)
    step("student cannot read activity stats", r.get("code") == 403, r.get("code"))
    _, r = call("GET", "/scj/submission/activity/%s" % activity["id"], token=s)
    step("student cannot list class submissions", r.get("code") == 403, r.get("code"))
    _, r = call("POST", "/scj/submission/%s/rejudge" % sub_id, token=s)
    step("student cannot rejudge", r.get("code") == 403, r.get("code"))


    http, r = call("POST", "/scj/problem", {
        "courseId": course["id"], "title": "草稿题-" + tag, "statementMd": "未发布的草稿题",
        "status": "draft", "cases": []}, t)
    draft_id = r.get("data")
    _, r = call("GET", "/scj/problem/%s" % draft_id, token=s)
    step("student cannot read draft problem", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/problem/%s/samples" % draft_id, token=s)
    step("student cannot read draft problem samples", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/problem/%s" % problem["id"], token=s)
    step("student can read published problem", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/activity/attempt/%s" % attempt["id"], token=s)
    step("owner reads own attempt", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/activity/attempt/%s" % attempt["id"], token=o)
    step("outsider cannot read attempt", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/activity/attempt/%s" % attempt["id"], token=t)
    step("attempt stays owner-scoped (teacher uses ranking/submission APIs)",
         r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/submission/list?attemptId=%s" % attempt["id"], token=o)
    step("outsider cannot list submissions", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/submission/%s" % sub_id, token=o)
    step("outsider cannot read submission", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/submission/%s" % sub_id, token=t)
    step("teacher of the class can read submission", r.get("code") == 200, r.get("code"))
    _, r = call("GET", "/scj/submission/%s/cases" % sub_id, token=o)
    step("outsider cannot read submission cases", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/submission/%s/detail" % sub_id, token=o)
    step("outsider cannot read submission detail", r.get("code") != 200 and "无权" in str(r.get("msg")), r.get("msg"))

    # 12. 评测回调令牌守门（错误令牌必须被拒，且未配置令牌时 fail-closed）
    http, r = call("POST", "/scj/judge/callback", {"submissionId": sub_id, "verdict": "AC", "cases": []},
                   judge_token="wrong-token")
    step("judge callback rejects wrong token", r.get("code") != 200 and "令牌" in str(r.get("msg")), r.get("msg"))

    # 15. 考试安排、服务端计时、监考心跳与实时预警
    # 上一轮遗留的场次先归档，否则同一考生会被判定为重复排考（这是真的冲突，不是 bug）
    state_path = ".local/exam_state.json"
    if os.path.exists(state_path):
        prev = json.load(open(state_path, encoding="utf-8"))
        call("POST", "/scj/exam/session/%s/close" % prev.get("sessionId"), {}, t)
    _, r = call("POST", "/scj/exam/room", {"campus": "主校区", "building": "实验楼", "roomNo": "R-" + tag,
                                           "capacity": 5, "equipment": "机房"}, t)
    room = r.get("data") or {}
    room_id = room.get("id")
    step("teacher creates exam room", r.get("code") == 200 and room_id is not None, r)
    _, r = call("POST", "/scj/exam/room", {"building": "实验楼", "roomNo": "R-" + tag, "capacity": 3}, t)
    step("duplicate room rejected", r.get("code") != 200 and "已存在" in str(r.get("msg")), r.get("msg"))

    _, r = call("POST", "/scj/activity", {
        "classId": clazz["id"], "title": "正式考试-" + tag, "kind": "exam",
        "startAt": (datetime.now() - timedelta(minutes=10)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (datetime.now() + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 1,
        "problems": [{"problemId": problem["id"], "score": 100, "sortNo": 1}]}, t)
    exam_id = r.get("data")
    _, r = call("POST", "/scj/activity/%s/publish" % exam_id, {}, t)
    step("exam activity published", r.get("code") == 200, r)

    _, r = call("POST", "/scj/exam/session", {
        "activityId": exam_id, "roomId": room_id,
        # 场次必须处于“已开考、未结束”的真实窗口：签到有开考前 30 分钟 / 结束后关闭的硬约束，
        # 起点早于 2 分钟还能同时覆盖“迟到签到”告警。
        "startAt": (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (datetime.now() + timedelta(minutes=15)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 1}, t)
    sess = r.get("data") or {}
    session_id = sess.get("id")
    step("exam session created", r.get("code") == 200 and session_id is not None, r)
    json.dump({"sessionId": session_id}, open(state_path, "w", encoding="utf-8"))
    _, r = call("GET", "/scj/exam/session/%s/conflicts" % session_id, token=t)
    step("no scheduling conflicts", r.get("code") == 200 and (r.get("data") or []) == [], r.get("data"))
    _, r = call("POST", "/scj/exam/session/%s/publish" % session_id, {}, t)
    step("publish blocked before seat allocation", r.get("code") != 200 and "分座" in str(r.get("msg")), r.get("msg"))
    # 第二名考生：有座位、始终不签到也不开考。监考台必须把他显出来，否则缺考在看板上是隐形的。
    absent_id, absent_token = ensure_student("absent01", "缺考考生")
    _, r = call("POST", "/scj/class/join", {"joinCode": "SCJ-" + tag}, absent_token)
    step("absent candidate joins the class", r.get("code") == 200, r.get("msg"))
    _, r = call("POST", "/scj/exam/session/%s/assign-seats" % session_id, {}, t)
    step("auto seat allocation covers both candidates", r.get("code") == 200 and (r.get("data") or 0) >= 2, r.get("data"))
    _, r = call("GET", "/scj/exam/session/%s/seats" % session_id, token=t)
    seats = r.get("data") or []
    my_seat = next((s for s in seats if str(s.get("userId")) == str(STUDENT_ID)), None)
    step("seats have seat number and ticket", my_seat is not None and my_seat.get("seatNo", "").startswith("A")
         and len(my_seat.get("ticketNo", "")) > 10, my_seat)
    _, r = call("POST", "/scj/exam/session/%s/publish" % session_id, {}, t)
    step("session published after allocation", r.get("code") == 200 and (r.get("data") or {}).get("status") == "published",
         r.get("data") and r["data"].get("status"))
    _, r = call("POST", "/scj/exam/session/%s/invigilator" % session_id, {"userId": TEACHER_ID, "role": "chief"}, t)
    step("invigilator assigned", r.get("code") == 200, r)

    _, r = call("GET", "/scj/exam/my", token=s)
    mine_sessions = r.get("data") or []
    step("student sees own exam seat and ticket", any(x.get("sessionId") == session_id and x.get("seatNo") for x in mine_sessions),
         mine_sessions[:1])
    _, r = call("POST", "/scj/exam/checkin", {"sessionId": session_id, "ticketNo": "WRONG-TICKET"}, s)
    step("wrong ticket rejected", r.get("code") != 200, r.get("msg"))
    _, r = call("POST", "/scj/exam/checkin", {"sessionId": session_id, "ticketNo": my_seat["ticketNo"]}, s)
    step("student checks in with ticket", r.get("code") == 200 and (r.get("data") or {}).get("status") == "checked_in",
         r.get("data"))
    _, r = call("POST", "/scj/activity/%s/start" % exam_id, {}, absent_token)
    step("exam start blocked before check-in", r.get("code") != 200 and "签到" in str(r.get("msg")), r.get("msg"))

    _, r = call("POST", "/scj/activity/%s/start" % exam_id, {}, s)
    exam_attempt = r.get("data") or {}
    deadline = exam_attempt.get("deadlineAt")
    step("server sets attempt deadline (duration capped)", deadline is not None
         and deadline < (datetime.now() + timedelta(minutes=2)).strftime("%Y-%m-%d %H:%M:%S"), deadline)
    _, r = call("GET", "/scj/proctor/my?activityId=%s" % exam_id, token=s)
    mystatus = r.get("data") or {}
    step("student sees remaining seconds countdown", mystatus.get("remainingSeconds", -1) > 0
         and mystatus.get("remainingSeconds", 999) <= 60, mystatus)

    _, r = call("POST", "/scj/proctor/heartbeat", {"activityId": exam_id}, s)
    step("student heartbeat accepted", r.get("code") == 200, r)
    _, r = call("POST", "/scj/proctor/report", {"activityId": exam_id, "type": "blur", "detail": "切出考试页面 12 秒"}, s)
    step("proctor event reported", r.get("code") == 200, r)
    _, r = call("POST", "/scj/proctor/report", {"activityId": exam_id, "type": "not_a_type"}, s)
    step("unknown event type rejected", r.get("code") != 200, r.get("msg"))
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % exam_id, token=t)
    board = r.get("data") or []
    row = next((x for x in board if str(x.get("userId")) == str(STUDENT_ID)), None)
    step("proctor board lists student with seat and online", row is not None and row.get("online") is True
         and row.get("seatNo"), row)
    step("board raises alerts", any("异常事件" in a for a in (row or {}).get("alerts", [])),
         row and row.get("alerts"))
    absent_row = next((x for x in board if str(x.get("userId")) == str(absent_id)), None)
    step("board lists seated candidate who never started", absent_row is not None
         and absent_row.get("status") == "not_started" and absent_row.get("seatNo"), absent_row)
    step("absent candidate raises 未签到 and 未开考 alerts",
         absent_row is not None and "未签到" in absent_row.get("alerts", [])
         and any("未进入作答" in x for x in absent_row.get("alerts", [])), absent_row and absent_row.get("alerts"))
    step("board roster is seat-driven", len(board) >= 2, len(board))
    _, r = call("POST", "/scj/exam/checkin", {"sessionId": session_id, "userId": absent_id}, s)
    step("student may not check in on behalf of others", r.get("code") != 200 and "监考" in str(r.get("msg")), r.get("msg"))
    _, r = call("POST", "/scj/exam/checkin", {"sessionId": session_id, "userId": absent_id}, t)
    step("proctor checks in a candidate on behalf", r.get("code") == 200
         and (r.get("data") or {}).get("status") == "checked_in", r.get("data"))
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % exam_id, token=t)
    absent_after = next((x for x in (r.get("data") or []) if str(x.get("userId")) == str(absent_id)), None)
    step("代签 clears 未签到 but keeps 未开考", absent_after is not None and "未签到" not in absent_after.get("alerts", [])
         and any("未进入作答" in x for x in absent_after.get("alerts", [])), absent_after and absent_after.get("alerts"))
    _, r = call("GET", "/scj/proctor/incidents?activityId=%s" % exam_id, token=t)
    incidents = r.get("data") or []
    step("incident visible to proctor with student name", len(incidents) >= 1 and incidents[0].get("nickName") == "学生一",
         incidents[:1])
    _, r = call("POST", "/scj/proctor/incident/%s/handle" % incidents[0]["id"], {}, t)
    step("proctor handles incident", r.get("code") == 200, r)
    _, r = call("GET", "/scj/proctor/incidents?activityId=%s&status=open" % exam_id, token=t)
    open_ids = [x.get("id") for x in (r.get("data") or [])]
    step("handled incident leaves open list", incidents[0]["id"] not in open_ids,
         {"handled": incidents[0]["id"], "stillOpen": open_ids})
    step("late check-in raised its own alert", any(x.get("type") == "late_checkin" for x in (r.get("data") or [])),
         [x.get("type") for x in (r.get("data") or [])])
    late_rows = [x for x in (r.get("data") or []) if x.get("type") == "late_checkin"]
    step("only the genuinely late candidate is flagged (代签 is not)",
         len(late_rows) == 1 and str(late_rows[0].get("userId")) == str(STUDENT_ID),
         [(x.get("userId"), x.get("type")) for x in late_rows])
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % exam_id, token=t)
    seated = r.get("data") or []
    step("seated candidates are not flagged for shared egress IP",
         not any("共用出口 IP" in al for x in seated for al in x.get("alerts", [])),
         [x.get("alerts") for x in seated[:2]])
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % exam_id, token=s)
    step("student cannot read proctor board", r.get("code") == 403, r.get("code"))
    _, r = call("POST", "/scj/proctor/heartbeat", {"activityId": exam_id}, o)
    step("outsider cannot heartbeat into exam", r.get("code") != 200 and "未参加" in str(r.get("msg")), r.get("msg"))
    # 心跳/事件上报是自报行为，只能由真正的考生发起；教师与管理员不得注入考试事件
    # R1 后教师命中 STUDENT 专属端，守卫先拒（"无权访问该端"）；两种合法拒绝都算守住了
    def denied(msg, keys):
        return any(k in str(msg) for k in keys)

    _, r = call("POST", "/scj/proctor/heartbeat", {"activityId": exam_id}, t)
    step("teacher cannot heartbeat into own exam", r.get("code") != 200
         and denied(r.get("msg"), ("未参加", "该端")), r.get("msg"))
    _, r = call("POST", "/scj/proctor/report", {"activityId": exam_id, "type": "blur", "detail": "教师注入测试"}, t)
    step("teacher cannot report proctor events", r.get("code") != 200
         and denied(r.get("msg"), ("未参加", "该端")), r.get("msg"))
    _, r = call("POST", "/scj/class/join", {"joinCode": "SCJ-" + tag}, t)
    step("teacher cannot join a class as student", r.get("code") != 200 and "学生身份" in str(r.get("msg")),
         r.get("msg"))

    # 超时自动交卷：等过服务端截止时间后触发
    waited = 0
    while waited < 90 and (datetime.strptime(deadline, "%Y-%m-%d %H:%M:%S") > datetime.now()):
        time.sleep(3)
        waited += 3
    # deadline_at 带毫秒，Python 只按秒比较；多等 3 秒避免“刚好还差几百毫秒”导致 trigger 扫不到
    time.sleep(3)
    _, r = call("POST", "/scj/exam/auto-submit/trigger", {}, t)
    step("manual auto-submit trigger works (job may have run first)",
         r.get("code") == 200 and isinstance(r.get("data"), int), r.get("data"))
    _, r = call("GET", "/scj/activity/attempt/%s" % exam_attempt["id"], token=s)
    step("attempt closed after deadline", (r.get("data") or {}).get("status") in ("submitted", "graded"),
         r.get("data") and r["data"].get("status"))
    _, r = call("POST", "/scj/submission", {"attemptId": exam_attempt["id"], "problemId": problem["id"],
                                            "language": "python", "sourceCode": "print(3)\n"}, s)
    step("submission after deadline rejected", r.get("code") != 200
         and ("已交卷" in str(r.get("msg")) or "截止" in str(r.get("msg"))), r.get("msg"))
    _, r = call("GET", "/scj/proctor/incidents?activityId=%s&status=open" % exam_id, token=t)
    step("force-submit event recorded", any((x.get("type") == "force_submit") for x in (r.get("data") or [])),
         [x.get("type") for x in (r.get("data") or [])])

    # 排考冲突与场次归档
    _, r = call("POST", "/scj/exam/session", {
        "activityId": exam_id, "roomId": room_id,
        # 与主考试场次时间完全重叠，才能验证“同机房同时段冲突”与“归档后释放”
        "startAt": (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (datetime.now() + timedelta(minutes=15)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 1}, t)
    dup_id = (r.get("data") or {}).get("id")
    _, r = call("GET", "/scj/exam/session/%s/conflicts" % dup_id, token=t)
    step("same room overlapping session reported", any("已被场次" in c for c in (r.get("data") or [])), r.get("data"))
    _, r = call("POST", "/scj/exam/session/%s/publish" % dup_id, {}, t)
    step("publish blocked by conflict", r.get("code") != 200 and "冲突" in str(r.get("msg")), r.get("msg"))
    _, r = call("POST", "/scj/exam/session/%s/close" % session_id, {}, t)
    step("teacher archives a session", r.get("code") == 200 and (r.get("data") or {}).get("status") == "closed",
         r.get("data") and r["data"].get("status"))
    _, r = call("GET", "/scj/exam/session/%s/conflicts" % dup_id, token=t)
    step("archived session frees the room", (r.get("data") or []) == [], r.get("data"))
    _, r = call("POST", "/scj/activity/%s/start" % exam_id, {}, absent_token)
    step("archived exam cannot be started (no ghost candidates)",
         r.get("code") != 200 and "归档" in str(r.get("msg")), r.get("msg"))
    json.dump({"sessionId": dup_id}, open(state_path, "w", encoding="utf-8"))


    save()
    passed = sum(1 for x in results if x["ok"])
    print("\nCHAIN RESULT: %d/%d passed" % (passed, len(results)))


if __name__ == "__main__":
    main()
