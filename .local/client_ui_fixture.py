# -*- coding: utf-8 -*-
"""考试客户端 UI E2E 夹具：未来 90 秒开考的正式场次 + 一次性考试密码。

用法：python .local/client_ui_fixture.py
输出：.local/client_ui_fixture.json
"""
import json
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
META = json.load(open(".local/tokens.json", encoding="utf-8"))
TOKENS = META["tokens"]
teacher = TOKENS["teacher"]
student = TOKENS["student"]
tag = datetime.now().strftime("%H%M%S")


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            return json.loads(raw)
        except Exception:
            return {"code": e.code, "raw": raw[:300]}


def need(name, r, cond=None):
    ok = r.get("code") == 200 and (cond is None or cond(r))
    print(("[PASS] " if ok else "[FAIL] ") + name + " :: " + json.dumps(r, ensure_ascii=False)[:260])
    if not ok:
        raise SystemExit(1)
    return r.get("data")


def main():
    # 上一轮夹具的场次仍在 published 时会与新场次撞考生的时间冲突，先归档再建
    try:
        prev = json.load(open(".local/client_ui_fixture.json", encoding="utf-8"))
    except Exception:
        prev = {}
    if prev.get("sessionId"):
        r = call("POST", "/scj/exam/session/%s/close" % prev["sessionId"], {}, teacher)
        print("close previous session", prev["sessionId"], r.get("code"))

    need("create course", call("POST", "/scj/course", {
        "code": "UI-" + tag, "name": "客户端 UI 验证课程 " + tag, "term": "2026秋"}, teacher))
    courses = call("GET", "/scj/course/my", token=teacher)["data"]
    course = next(c for c in courses if c["code"] == "UI-" + tag)

    need("create class", call("POST", "/scj/class", {
        "courseId": course["id"], "name": "UI 班 " + tag, "joinCode": "UIC-" + tag}, teacher))
    classes = call("GET", "/scj/class/list?courseId=%s" % course["id"], token=teacher)["data"]
    clazz = next(c for c in classes if c["joinCode"] == "UIC-" + tag)
    need("student joins class", call("POST", "/scj/class/join", {"joinCode": "UIC-" + tag}, student))

    need("create problem", call("POST", "/scj/problem", {
        "courseId": course["id"], "title": "客户端 A+B " + tag,
        "difficulty": 1, "statementMd": "输入两个整数，输出它们的和。",
        "inputSpec": "a b", "outputSpec": "a+b", "sampleJson": "[]",
        "languages": "python", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "cases": [
            {"inputData": "1 2\n", "expectedOutput": "3\n", "score": 100, "sortNo": 1, "sampleFlag": "Y"},
        ]}, teacher))
    problems = call("GET", "/scj/problem/list?courseId=%s" % course["id"], token=teacher)["rows"]
    problem = next(p for p in problems if p["title"] == "客户端 A+B " + tag)
    need("publish problem", call("POST", "/scj/problem/%s/publish" % problem["id"], {}, teacher))

    act_start = (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S")
    act_end = (datetime.now() + timedelta(hours=3)).strftime("%Y-%m-%d %H:%M:%S")
    need("create activity", call("POST", "/scj/activity", {
        "courseId": course["id"], "classId": clazz["id"], "title": "客户端 UI 考试 " + tag,
        "kind": "exam", "startAt": act_start, "endAt": act_end, "durationMin": 120,
        "problems": [{"problemId": problem["id"], "score": 100, "sortNo": 1}]}, teacher))
    activities = call("GET", "/scj/activity/list?courseId=%s" % course["id"], token=teacher)["rows"]
    activity = next(a for a in activities if a["title"] == "客户端 UI 考试 " + tag)
    need("publish activity", call("POST", "/scj/activity/%s/publish" % activity["id"], {}, teacher))

    room = need("create room", call("POST", "/scj/exam/room", {
        "campus": "主校区", "building": "客户端楼", "roomNo": "UI-" + tag, "capacity": 30}, teacher))

    start_dt = datetime.now() + timedelta(seconds=90)
    end_dt = datetime.now() + timedelta(hours=2)
    session = need("create session", call("POST", "/scj/exam/session", {
        "activityId": activity["id"], "roomId": room["id"],
        "startAt": start_dt.strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": end_dt.strftime("%Y-%m-%d %H:%M:%S"), "durationMin": 110}, teacher))
    need("assign seats", call("POST", "/scj/exam/session/%s/assign-seats" % session["id"], token=teacher))
    need("publish session", call("POST", "/scj/exam/session/%s/publish" % session["id"], token=teacher))
    need("client required", call("POST", "/scj/exam/session/%s/client-required" % session["id"],
                                 {"required": True}, teacher))
    codes = need("entry codes", call("POST", "/scj/exam/session/%s/entry-codes" % session["id"], {}, teacher))
    mine = next(c for c in codes["codes"] if str(c["userId"]) == str(META["users"]["student"]))
    need("student check-in", call("POST", "/scj/exam/checkin", {"sessionId": session["id"]}, student))

    fixture = {
        "activityId": activity["id"], "sessionId": session["id"], "roomId": room["id"],
        "problemId": problem["id"], "password": mine["code"],
        "startAt": int(start_dt.timestamp() * 1000), "endAt": int(end_dt.timestamp() * 1000),
        "activityTitle": "客户端 UI 考试 " + tag, "problemTitle": "客户端 A+B " + tag,
        "tag": tag
    }
    with open(".local/client_ui_fixture.json", "w", encoding="utf-8") as f:
        json.dump(fixture, f, ensure_ascii=False, indent=2)
    print("UI_FIXTURE: " + json.dumps(fixture, ensure_ascii=False))


if __name__ == "__main__":
    main()
