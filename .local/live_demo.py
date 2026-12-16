# -*- coding: utf-8 -*-
"""真实数据走查：一场 8 人的现场考试 + 主观题评阅，产出可截图的活数据。

刻意覆盖监考台的每一类告警：缺考、签到未开考、断线、无作答、超时、异常事件、共用出口 IP。
"""
import json
import sys
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
PW = "Load@1234"
AC_CODE = "a, b = map(int, input().split())\nprint(a + b)\n"
DURATION_MIN = 7
stop_beating = threading.Event()


def call(method, path, body=None, token=None, timeout=30):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw.decode())
        except Exception:
            return e.code, {"raw": raw.decode("utf-8", "replace")[:200]}


def login(username, password=PW):
    _, r = call("POST", "/auth/login", {"clientId": CLIENT, "grantType": "password", "tenantId": "000000",
                                        "username": username, "password": password})
    return (r.get("data") or {}).get("access_token")


def beat(name, token, once=False):
    _, r = call("POST", "/scj/proctor/heartbeat", {"activityId": ACTIVITY["id"]}, token)
    if r.get("code") != 200:
        print("[beat-fail]", name, r.get("msg"))
    if once:
        return
    while not stop_beating.wait(25):
        call("POST", "/scj/proctor/heartbeat", {"activityId": ACTIVITY["id"]}, token)


SUBJECTIVE_TEXT = (
    "思路：先用堆维护当前已选边中的最小权值边，每次取出不形成环的最短边并加入生成树；"
    "环判定用并查集，路径压缩后单次近似常数。总复杂度 O(E log E)，因为排序主导。"
    "与 Prim 相比，Kruskal 更适合稀疏图，边数远小于点数平方时优势明显；"
    "稠密图下 Prim 用斐波那契堆可到 O(E + V log V)。"
)

def main():
    tag = datetime.now().strftime("%H%M%S")
    fixture = json.load(open(".local/tokens.json", encoding="utf-8"))
    tokens = fixture["tokens"]
    users = fixture["users"]
    t = tokens["teacher"]
    admin = tokens["admin"]

    # 考生账号（压测时已建，缺失则补建）
    _, r = call("GET", "/system/user/list?pageSize=300", token=admin)
    rows = r.get("rows") or []
    existing = {u["userName"]: str(u["userId"]) for u in rows}
    _, r = call("GET", "/system/role/list?roleKey=scj_student", token=admin)
    role_id = (r.get("rows") or [{}])[0].get("roleId")
    students = ["load%02d" % i for i in range(1, 9)]
    for name in students:
        if name not in existing:
            call("POST", "/system/user", {"userName": name, "nickName": "考生" + name[-2:], "password": PW,
                                          "roleIds": [role_id], "deptId": 103}, admin)
            _, r = call("GET", "/system/user/list?pageSize=300", token=admin)
            existing = {u["userName"]: str(u["userId"]) for u in (r.get("rows") or [])}
    ids = {n: existing[n] for n in students}
    st = {}
    for name in students:
        st[name] = login(name)
        if not st[name]:
            raise SystemExit("cannot login " + name)
    print("[ok] 8 名考生已登录")

    # 课程 / 教学班 / 题目（编程 + 主观）
    _, r = call("POST", "/scj/course", {"code": "DEMO-" + tag, "name": "程序设计基础（现场演示）", "term": "2026秋",
                                        "description": "监考与评阅真实数据走查"}, t)
    course_id = r["data"]
    _, r = call("POST", "/scj/class", {"courseId": course_id, "name": "现场演示班", "joinCode": "DEMO-" + tag}, t)
    class_id = r["data"]
    join_code = "DEMO-" + tag
    for name in students:
        _, rr = call("POST", "/scj/class/join", {"joinCode": join_code}, st[name])
        if rr.get("code") != 200:
            raise SystemExit("join failed %s: %s" % (name, rr))
    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "A+B（现场考试）", "type": "programming", "difficulty": 1,
        "statementMd": "输入两个整数，输出它们的和。", "inputSpec": "一行两个整数", "outputSpec": "一个整数",
        "languages": "python", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "sampleJson": "[]",
        "cases": [{"inputData": "1 2", "expectedOutput": "3", "score": 50, "sortNo": 1, "sampleFlag": "Y"},
                  {"inputData": "8 13", "expectedOutput": "21", "score": 50, "sortNo": 2, "sampleFlag": "N"}]}, t)
    prog_id = r["data"]
    call("POST", "/scj/problem/%s/publish" % prog_id, {}, t)
    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "最小生成树算法对比（主观题）", "type": "subjective", "difficulty": 4,
        "statementMd": "比较 Kruskal 与 Prim 两种最小生成树算法的思路、复杂度与适用场景，并说明在稀疏图上"
                        "为何通常优先选择 Kruskal。要求给出关键步骤与复杂度推导。",
        "inputSpec": "", "outputSpec": "", "languages": "", "timeLimitMs": 0, "memoryLimitMb": 0,
        "sampleJson": "[]",
        "rubricJson": json.dumps([
            {"name": "算法思路", "max": 10, "hint": "说清两种算法的贪心策略与实现结构"},
            {"name": "复杂度", "max": 6, "hint": "给出 O(E log E) 与 Prim 的两种实现复杂度"},
            {"name": "适用场景", "max": 4, "hint": "稀疏图/稠密图的取舍与理由"}], ensure_ascii=False)}, t)
    subj_id = r["data"]
    call("POST", "/scj/problem/%s/publish" % subj_id, {}, t)

    now = datetime.now()
    _, r = call("POST", "/scj/activity", {
        "classId": class_id, "title": "期末正式考试-" + tag, "kind": "exam",
        "startAt": now.strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (now + timedelta(minutes=DURATION_MIN)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": DURATION_MIN,
        "problems": [{"problemId": prog_id, "score": 40, "sortNo": 1},
                     {"problemId": subj_id, "score": 60, "sortNo": 2}]}, t)
    ACTIVITY["id"] = r["data"]
    call("POST", "/scj/activity/%s/publish" % ACTIVITY["id"], {}, t)
    print("[ok] 考试活动 %s 已发布（时长 %d 分钟）" % (ACTIVITY["id"], DURATION_MIN))

    # 考场与场次
    _, r = call("POST", "/scj/exam/room", {"campus": "主校区", "building": "实验楼", "roomNo": "DEMO-" + tag,
                                           "capacity": 20, "equipment": "机房"}, t)
    room_id = (r.get("data") or {}).get("id")
    _, r = call("POST", "/scj/exam/session", {
        "activityId": ACTIVITY["id"], "roomId": room_id,
        "startAt": now.strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (now + timedelta(minutes=DURATION_MIN)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": DURATION_MIN}, t)
    session_id = (r.get("data") or {}).get("id")
    _, r = call("POST", "/scj/exam/session/%s/assign-seats" % session_id, {}, t)
    print("[ok] 座位分配 %s 个" % r.get("data"))
    call("POST", "/scj/exam/session/%s/publish" % session_id, {}, t)
    call("POST", "/scj/exam/session/%s/invigilator" % session_id, {"userId": users["teacher"], "role": "chief"}, t)
    _, r = call("GET", "/scj/exam/session/%s/seats" % session_id, token=t)
    seats = {str(s["userId"]): s for s in (r.get("data") or [])}
    json.dump({"activityId": ACTIVITY["id"], "sessionId": session_id, "classId": class_id,
               "progId": prog_id, "subjId": subj_id, "tag": tag},
              open(".local/live_demo.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)

    def start(name):
        _, rr = call("POST", "/scj/activity/%s/start" % ACTIVITY["id"], {}, st[name])
        if rr.get("code") != 200:
            raise SystemExit("start failed %s: %s" % (name, rr.get("msg")))
        return rr["data"]["id"]

    def check_in(name):
        ticket = seats[ids[name]]["ticketNo"]
        _, rr = call("POST", "/scj/exam/checkin", {"sessionId": session_id, "ticketNo": ticket}, st[name])
        if rr.get("code") != 200:
            raise SystemExit("checkin failed %s: %s" % (name, rr.get("msg")))

    def save(name, attempt_id, problem_id, payload):
        _, rr = call("POST", "/scj/answer", {"attemptId": attempt_id, "problemId": problem_id,
                                             "payload": json.dumps(payload, ensure_ascii=False)}, st[name])
        if rr.get("code") != 200:
            print("[save-fail]", name, rr.get("msg"))

    # 行为编排：每类告警都要有一个真实触发者
    check_in("load01"); a1 = start("load01")
    check_in("load02"); a2 = start("load02")
    check_in("load03"); a3 = start("load03")
    check_in("load04")                      # 签到但始终不进入作答
    # load05 完全不出现：缺考
    check_in("load06"); a6 = start("load06")
    check_in("load07"); a7 = start("load07")
    check_in("load08"); a8 = start("load08")

    save("load01", a1, prog_id, {"code": AC_CODE, "language": "python"})
    save("load01", a1, subj_id, {"text": SUBJECTIVE_TEXT})
    save("load02", a2, subj_id, {"text": SUBJECTIVE_TEXT[:120]})
    save("load03", a3, prog_id, {})         # 空作答，保持"无作答"
    save("load06", a6, prog_id, {"code": AC_CODE, "language": "python"})
    save("load06", a6, subj_id, {"text": SUBJECTIVE_TEXT + " 另外还写了并查集按秩合并的细节。"})
    save("load08", a8, prog_id, {"code": "print(0)", "language": "python"})
    save("load08", a8, subj_id, {"text": "只答了半句：Kruskal 要排序。"})

    _, _ = call("POST", "/scj/submission", {"attemptId": a1, "problemId": prog_id, "language": "python",
                                            "sourceCode": AC_CODE}, st["load01"])
    _, _ = call("POST", "/scj/submission", {"attemptId": a6, "problemId": prog_id, "language": "python",
                                            "sourceCode": AC_CODE}, st["load06"])
    _, _ = call("POST", "/scj/submission", {"attemptId": a8, "problemId": prog_id, "language": "python",
                                            "sourceCode": "print(0)\n"}, st["load08"])

    call("POST", "/scj/proctor/report", {"activityId": ACTIVITY["id"], "type": "blur",
                                         "detail": "切出考试页面 18 秒"}, st["load02"])
    call("POST", "/scj/proctor/report", {"activityId": ACTIVITY["id"], "type": "paste",
                                         "detail": "粘贴 320 字符"}, st["load02"])

    threads = []
    for n in ["load01", "load02", "load03", "load06", "load08"]:
        th = threading.Thread(target=beat, args=(n, st[n]), daemon=True)
        th.start()
        threads.append(th)
    beat("load07", st["load07"], once=True)   # 只跳一次，之后断线
    print("[ok] 心跳线程已启动；load07 只跳一次后将显示断线")

    # load06 提前交卷（模拟答完就走）
    time.sleep(20)
    _, r = call("POST", "/scj/activity/attempt/%s/submit" % a6, {}, st["load06"])
    print("[ok] load06 交卷：", r.get("code"), r.get("msg"))

    # 主观题 LLM 建议 + 教师终审（等到有人作答后即可）
    time.sleep(15)
    _, r = call("POST", "/scj/llm/review/batch", {"activityId": ACTIVITY["id"], "problemId": subj_id}, t)
    print("[ok] LLM 批量建议评阅：%s 份" % r.get("data"))
    _, r = call("GET", "/scj/llm/review/list?activityId=%s&problemId=%s" % (ACTIVITY["id"], subj_id), token=t)
    rows = r.get("data") or []
    for row in rows[:2]:
        _, rr = call("POST", "/scj/llm/decide", {"reviewId": row["id"], "decision": "accept"}, t)
        print("[ok] 教师采纳建议 review=%s -> %s" % (row.get("id"), rr.get("code")))
    if len(rows) > 2:
        _, rr = call("POST", "/scj/llm/decide", {"reviewId": rows[2]["id"], "decision": "override",
                                                 "finalScore": 30, "comment": "复杂度推导缺失，按评分标准给 30"}, t)
        print("[ok] 教师改判 review=%s -> %s" % (rows[2].get("id"), rr.get("code")))

    # 撑到"开考 5 分钟仍无作答"的阈值
    print("[wait] 继续观测到第 %d 分钟，让无作答/超时告警自然触发" % (DURATION_MIN - 1))
    stop_beating.wait(60 * (DURATION_MIN - 2))
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % ACTIVITY["id"], token=t)
    board = r.get("data") or []
    print("\n=== 监考台（%d 行） ===" % len(board))
    for row in board:
        print("%-6s %-8s %-12s answered=%s/%s online=%s status=%-11s alerts=%s"
              % (row.get("seatNo") or "-", row.get("nickName") or "-", row.get("checkedInAt") or "未签到",
                 row.get("answered"), row.get("total"), row.get("online"), row.get("status"),
                 "、".join(row.get("alerts") or [])))
    _, r = call("GET", "/scj/proctor/incidents?activityId=%s&status=open" % ACTIVITY["id"], token=t)
    inc = r.get("data") or []
    print("\n=== 待处理异常事件 %d 条 ===" % len(inc))
    for x in inc[:12]:
        print("  %-14s %-8s %s" % (x.get("type"), x.get("level"), (x.get("detail") or "")[:40]))
    _, r = call("GET", "/scj/stats/activity/%s/overview" % ACTIVITY["id"], token=t)
    print("\n=== 活动概览 ===")
    print(json.dumps(r.get("data"), ensure_ascii=False)[:700])
    stop_beating.set()


ACTIVITY = {"id": None}
if __name__ == "__main__":
    main()
