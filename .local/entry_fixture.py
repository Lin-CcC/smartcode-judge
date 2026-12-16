# -*- coding: utf-8 -*-
"""为入场冒烟准备一份全新可用的考试夹具：课程/班级/学生入班/题目/活动/考场。

用法：python .local/entry_fixture.py
输出：.local/entry_fixture.json {"activityId":..., "roomId":..., "courseId":..., "classId":...}
"""
import json
import sys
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
    print(("[PASS] " if ok else "[FAIL] ") + name + " :: " + json.dumps(r, ensure_ascii=False)[:300])
    if not ok:
        raise SystemExit(1)
    return r.get("data")


def main():
    need("create course", call("POST", "/scj/course", {
        "code": "ENT-" + tag, "name": "入场冒烟课程 " + tag, "term": "2026秋"}, teacher))
    courses = call("GET", "/scj/course/my", token=teacher)["data"]
    course = next(c for c in courses if c["code"] == "ENT-" + tag)

    need("create class", call("POST", "/scj/class", {
        "courseId": course["id"], "name": "入场班 " + tag, "joinCode": "ENTC-" + tag}, teacher))
    classes = call("GET", "/scj/class/list?courseId=%s" % course["id"], token=teacher)["data"]
    clazz = next(c for c in classes if c["joinCode"] == "ENTC-" + tag)
    need("student joins class", call("POST", "/scj/class/join", {"joinCode": "ENTC-" + tag}, student))

    need("create problem", call("POST", "/scj/problem", {
        "courseId": course["id"], "title": "入场冒烟 A+B " + tag,
        "difficulty": 1, "statementMd": "输入两个整数，输出和。",
        "inputSpec": "a b", "outputSpec": "a+b", "sampleJson": "[]",
        "languages": "python", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "cases": [
            {"inputData": "1 2\n", "expectedOutput": "3\n", "score": 100, "sortNo": 1, "sampleFlag": "Y"},
        ]}, teacher))
    problems = call("GET", "/scj/problem/list?courseId=%s" % course["id"], token=teacher)["rows"]
    problem = next(p for p in problems if p["title"] == "入场冒烟 A+B " + tag)
    need("publish problem", call("POST", "/scj/problem/%s/publish" % problem["id"], {}, teacher))

    start = (datetime.now() - timedelta(minutes=10)).strftime("%Y-%m-%d %H:%M:%S")
    end = (datetime.now() + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S")
    need("create activity", call("POST", "/scj/activity", {
        "courseId": course["id"], "classId": clazz["id"], "title": "入场冒烟考试 " + tag,
        "kind": "exam", "startAt": start, "endAt": end, "durationMin": 90,
        "problems": [{"problemId": problem["id"], "score": 100, "sortNo": 1}]}, teacher))
    activities = call("GET", "/scj/activity/list?courseId=%s" % course["id"], token=teacher)["rows"]
    activity = next(a for a in activities if a["title"] == "入场冒烟考试 " + tag)
    need("publish activity", call("POST", "/scj/activity/%s/publish" % activity["id"], {}, teacher))

    room = need("create room", call("POST", "/scj/exam/room", {
        "campus": "主校区", "building": "冒烟楼", "roomNo": "ENT-" + tag, "capacity": 30}, teacher))

    fixture = {"activityId": activity["id"], "roomId": room["id"],
               "courseId": course["id"], "classId": clazz["id"],
               "problemId": problem["id"], "tag": tag}
    with open(".local/entry_fixture.json", "w", encoding="utf-8") as f:
        json.dump(fixture, f, ensure_ascii=False, indent=2)
    print("FIXTURE: " + json.dumps(fixture, ensure_ascii=False))


if __name__ == "__main__":
    main()
