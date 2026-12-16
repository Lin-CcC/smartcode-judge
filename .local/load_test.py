# -*- coding: utf-8 -*-
"""SCJ 并发压测：批量考生同时开考、心跳、保存作答、提交评测。

用法：
    python .local/load_test.py --students 24 --label single-worker
前置：后端 18080、Redis 6380、MySQL 3307 已启动；评测 Worker 数量由调用方控制。

输出：吞吐、端到端延迟分位、错误率、成绩一致性校验，结果写 .local/load_result_<label>.json
"""
import argparse
import json
import statistics
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
AC_CODE = "a, b = map(int, input().split())\nprint(a + b)\n"
lock = threading.Lock()


def call(method, path, body=None, token=None, timeout=30):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read()
            try:
                return resp.status, json.loads(raw.decode())
            except Exception:
                return resp.status, raw.decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw.decode())
        except Exception:
            return e.code, raw.decode("utf-8", errors="replace")


def login(username, password):
    _, r = call("POST", "/auth/login", {"clientId": CLIENT, "grantType": "password", "tenantId": "000000",
                                        "username": username, "password": password})
    if r.get("code") != 200:
        raise SystemExit("login failed %s: %s" % (username, r))
    return r["data"]["access_token"]


def ensure_load_students(admin, count):
    _, r = call("GET", "/system/role/list?roleKey=scj_student", token=admin)
    rows = r.get("rows") or []
    role_id = rows[0]["roleId"]
    names = ["load%02d" % i for i in range(1, count + 1)]
    _, r = call("GET", "/system/user/list?pageSize=200", token=admin)
    existing = {u["userName"]: u["userId"] for u in (r.get("rows") or [])}
    created = []
    for name in names:
        if name in existing:
            created.append(name)
            continue
        call("POST", "/system/user", {"userName": name, "nickName": "压测" + name, "password": "Load@1234",
                                      "roleIds": [role_id], "deptId": 103}, admin)
        created.append(name)
    return created


def percentile(values, pct):
    if not values:
        return None
    ordered = sorted(values)
    idx = min(len(ordered) - 1, int(len(ordered) * pct / 100.0))
    return ordered[idx]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--students", type=int, default=24)
    parser.add_argument("--label", default="run")
    parser.add_argument("--heartbeat-rounds", type=int, default=3)
    args = parser.parse_args()

    tokens = json.load(open(".local/tokens.json", encoding="utf-8"))
    admin = tokens["tokens"]["admin"]
    teacher = tokens["tokens"]["teacher"]
    tag = datetime.now().strftime("%H%M%S")
    report = {"label": args.label, "students": args.students, "startedAt": datetime.now().isoformat()}

    names = ensure_load_students(admin, args.students)
    report["studentAccounts"] = len(names)

    # 1. 一套考试数据
    _, r = call("POST", "/scj/course", {"code": "LOAD-" + tag, "name": "压测课程", "term": "2026秋",
                                        "description": "并发压测"}, teacher)
    course_id = r["data"]
    _, r = call("POST", "/scj/class", {"courseId": course_id, "name": "压测班-" + tag, "joinCode": "LOAD-" + tag}, teacher)
    class_id = r.get("data")
    if not class_id:
        raise SystemExit("cannot create class: %s" % r)
    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "压测题-" + tag, "type": "programming", "statementMd": "输入两个整数输出其和",
        "difficulty": 1, "languages": "python", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "cases": [{"inputData": "1 2", "expectedOutput": "3", "score": 50, "sortNo": 1, "sampleFlag": "Y"},
                  {"inputData": "10 20", "expectedOutput": "30", "score": 50, "sortNo": 2, "sampleFlag": "N"}]}, teacher)
    problem_id = r["data"]
    call("POST", "/scj/problem/%s/publish" % problem_id, {}, teacher)
    _, r = call("POST", "/scj/activity", {
        "classId": class_id, "title": "压测考试-" + tag, "kind": "exam",
        "startAt": (datetime.now() - timedelta(minutes=1)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (datetime.now() + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 60,
        "problems": [{"problemId": problem_id, "score": 100, "sortNo": 1}]}, teacher)
    activity_id = r["data"]
    _, r = call("POST", "/scj/activity/%s/publish" % activity_id, {}, teacher)
    if r.get("code") != 200:
        raise SystemExit("cannot publish activity: %s" % r)

    # 2. 并发登录 + 加入班级
    student_tokens = {}
    errors = []

    def join(name):
        t = login(name, "Load@1234")
        _, rr = call("POST", "/scj/class/join", {"joinCode": "LOAD-" + tag}, t)
        if rr.get("code") != 200:
            errors.append(("join", name, rr.get("msg")))
        student_tokens[name] = t

    begin = time.time()
    with ThreadPoolExecutor(max_workers=min(32, len(names))) as pool:
        list(pool.map(join, names))
    report["loginJoinSeconds"] = round(time.time() - begin, 2)
    report["joinErrors"] = errors[:5]

    # 3. 并发开考（每人一次 start）
    attempts = {}

    def start(name):
        _, rr = call("POST", "/scj/activity/%s/start" % activity_id, {}, student_tokens[name])
        if rr.get("code") == 200:
            attempts[name] = rr["data"]["id"]

    begin = time.time()
    with ThreadPoolExecutor(max_workers=min(32, len(names))) as pool:
        list(pool.map(start, names))
    report["startSeconds"] = round(time.time() - begin, 2)
    report["startedCount"] = len(attempts)

    # 4. 并发心跳
    hb_lat = []

    def heartbeat(name):
        t0 = time.time()
        _, rr = call("POST", "/scj/proctor/heartbeat", {"activityId": activity_id}, student_tokens[name])
        if rr.get("code") == 200:
            hb_lat.append((time.time() - t0) * 1000)
        else:
            errors.append(("heartbeat", name, rr.get("msg")))

    begin = time.time()
    for _ in range(args.heartbeat_rounds):
        with ThreadPoolExecutor(max_workers=min(32, len(names))) as pool:
            list(pool.map(heartbeat, sorted(attempts)))
        time.sleep(0.2)
    hb_total = args.heartbeat_rounds * len(attempts)
    report["heartbeat"] = {"requests": hb_total, "seconds": round(time.time() - begin, 2),
                           "rps": round(hb_total / max(0.001, time.time() - begin), 1),
                           "p50ms": round(percentile(hb_lat, 50) or 0, 1),
                           "p95ms": round(percentile(hb_lat, 95) or 0, 1),
                           "errors": len([e for e in errors if e[0] == "heartbeat"])}

    # 5. 并发保存作答（每人 3 次，校验不丢写）
    def save(name):
        for i in range(3):
            _, rr = call("POST", "/scj/answer", {"attemptId": attempts[name], "problemId": problem_id,
                                                 "payload": json.dumps({"code": AC_CODE, "round": i})},
                         student_tokens[name])
            if rr.get("code") != 200:
                errors.append(("answer", name, rr.get("msg")))

    begin = time.time()
    with ThreadPoolExecutor(max_workers=min(32, len(attempts))) as pool:
        list(pool.map(save, sorted(attempts)))
    report["answerSave"] = {"seconds": round(time.time() - begin, 2),
                            "writes": len(attempts) * 3,
                            "errors": len([e for e in errors if e[0] == "answer"])}

    # 6. 并发提交评测并等待全部判完
    sub_lat = []

    def submit(name):
        t0 = time.time()
        _, rr = call("POST", "/scj/submission", {"attemptId": attempts[name], "problemId": problem_id,
                                                 "language": "python", "sourceCode": AC_CODE},
                     student_tokens[name])
        if rr.get("code") != 200:
            errors.append(("submit", name, rr.get("msg")))
            return
        sub_id = rr["data"]
        for _ in range(120):
            _, st = call("GET", "/scj/submission/%s" % sub_id, token=student_tokens[name])
            data = st.get("data") or {}
            if data.get("status") == "finished":
                sub_lat.append((time.time() - t0) * 1000)
                if data.get("verdict") != "AC":
                    errors.append(("verdict", name, data.get("verdict")))
                return
            time.sleep(0.5)
        errors.append(("timeout", name, "not judged"))

    begin = time.time()
    with ThreadPoolExecutor(max_workers=min(32, len(attempts))) as pool:
        list(pool.map(submit, sorted(attempts)))
    drain = time.time() - begin
    report["submissions"] = {"count": len(sub_lat), "drainSeconds": round(drain, 2),
                             "throughputPerSec": round(len(sub_lat) / max(0.001, drain), 2),
                             "p50ms": round(percentile(sub_lat, 50) or 0),
                             "p95ms": round(percentile(sub_lat, 95) or 0),
                             "maxMs": round(max(sub_lat) if sub_lat else 0)}

    # 7. 一致性校验：全部考生成绩应为 100
    _, r = call("GET", "/scj/grade/activity/%s" % activity_id, token=teacher)
    grades = r.get("data") or []
    perfect = sum(1 for g in grades if float(g.get("score") or 0) == 100.0)
    report["gradeConsistency"] = {"gradeRows": len(grades), "scoreIs100": perfect,
                                  "expected": len(attempts), "ok": len(grades) == len(attempts) and perfect == len(attempts)}
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % activity_id, token=teacher)
    board = r.get("data") or []
    report["proctorBoard"] = {"rows": len(board), "online": sum(1 for x in board if x.get("online")),
                              "submitted": sum(1 for x in board if x.get("status") != "in_progress")}
    from collections import Counter
    report["errorKinds"] = {"%s: %s" % (k, str(m)[:60]): n for (k, m), n in
                            Counter((e[0], str(e[2])[:60]) for e in errors).most_common(10)}
    report["errors"] = errors[:20]
    report["errorCount"] = len(errors)
    report["finishedAt"] = datetime.now().isoformat()

    out = ".local/load_result_%s.json" % args.label
    json.dump(report, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
