# -*- coding: utf-8 -*-
import json
import urllib.error
import urllib.request
from datetime import datetime, timedelta

BASE = "http://127.0.0.1:18080"
C = "e5cd7e4891bf95d1d19206ce24a7b32e"
T = json.load(open(".local/tokens.json", encoding="utf-8"))["tokens"]


def call(m, p, b=None, t=None):
    d = None if b is None else json.dumps(b).encode()
    r = urllib.request.Request(BASE + p, data=d, method=m)
    r.add_header("Content-Type", "application/json")
    r.add_header("clientid", C)
    if t:
        r.add_header("Authorization", "Bearer " + t)
    try:
        with urllib.request.urlopen(r) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        return json.loads(e.read().decode())


r = call("POST", "/scj/class", {"courseId": 4, "name": "界面班", "joinCode": "UI-JOIN-TEST"}, T["teacher"])
title = "界面评测练习-" + datetime.now().strftime("%H%M%S")
print("class", r)
r = call("GET", "/scj/class/list?courseId=4", t=T["teacher"])
cls = [c for c in r["data"] if c["joinCode"] == "UI-JOIN-TEST"][0]
start = (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S")
end = (datetime.now() + timedelta(hours=5)).strftime("%Y-%m-%d %H:%M:%S")
# 自建一道独占标题的探测题：题目库里 'A+B Problem' 同名几十条，按标题在列表里选行会被别的会话新建的题顶掉
prob_title = "UI-PROBE-" + datetime.now().strftime("%H%M%S")
call("POST", "/scj/problem", {
    "courseId": 4, "title": prob_title, "type": "programming", "difficulty": 1,
    "statementMd": "输入两个整数，输出它们的和。", "inputSpec": "一行两个整数",
    "outputSpec": "一个整数", "sampleJson": "[]", "languages": "python,java,c,cpp",
    "timeLimitMs": 3000, "memoryLimitMb": 128,
    "cases": [
        {"inputData": "1 2\n", "expectedOutput": "3\n", "score": 100, "sortNo": 1, "sampleFlag": "Y"},
        {"inputData": "10 20\n", "expectedOutput": "30\n", "score": 100, "sortNo": 2, "sampleFlag": "N"},
    ]}, T["teacher"])
rows = call("GET", "/scj/problem/list?courseId=4&pageSize=200", t=T["teacher"])["rows"]
prob = [p for p in rows if p["title"] == prob_title]
if not prob:
    raise SystemExit("探测题没建出来：" + prob_title)
prob_id = prob[0]["id"]
print("publish problem", call("POST", "/scj/problem/%s/publish" % prob_id, {}, T["teacher"]).get("code"))
r = call("POST", "/scj/activity", {
    "courseId": 4, "classId": 4, "title": title, "kind": "practice",
    "startAt": start, "endAt": end, "durationMin": 120,
    "problems": [{"problemId": prob_id, "score": 100, "sortNo": 1}]}, T["teacher"])
print("activity", r)
aid = r["data"]
print("publish", call("POST", "/scj/activity/%s/publish" % aid, {}, T["teacher"]))


# ---------- R2 界面夹具：一条待审申请 + 一个邀请码 ----------
def clear_register_rate_limits():
    from redis_scan import Resp
    r = Resp()
    cursor = "0"
    while True:
        cursor, keys = r.cmd("SCAN", cursor, "MATCH", "*register*", "COUNT", "1000")
        keys = [k for k in (keys or []) if "scj:rl:register:" in k]
        if keys:
            r.cmd("DEL", *keys)
        if cursor == "0":
            return


# 回收上一轮夹具：待审的 uiprobe* 驳回（理由须 ≥4 字），免得审核队列无限增长
old = call("GET", "/scj/application/list?status=pending&pageSize=200", t=T["orgadmin"])
for row in old.get("rows") or []:
    if str(row.get("userName", "")).startswith("uiprobe"):
        call("POST", "/scj/application/%s/reject" % row["id"], {"note": "界面夹具回收（自动化）"}, T["orgadmin"])

from redis_scan import Resp

clear_register_rate_limits()
cap = call("GET", "/scj/register/captcha")["data"]
raw = Resp().cmd("GET", "global:captcha_codes:" + cap["uuid"])
code = json.loads(raw) if isinstance(raw, str) and raw.startswith('"') else raw
apply_user = "uiprobe" + datetime.now().strftime("%H%M%S")
r = call("POST", "/scj/register/teacher", {
    "userName": apply_user, "nickName": "界面待审", "staffNo": "UI" + datetime.now().strftime("%H%M%S"),
    "phonenumber": "13800000000", "titleInfo": "界面夹具", "password": "E2ePass@123",
    "code": code, "uuid": cap["uuid"]})
print("apply", r.get("code"), apply_user)
inv = call("POST", "/scj/invite-code", {"roleKey": "scj_teacher", "maxUses": 5, "remark": "UIPROBE"}, T["orgadmin"])
print("invite", inv.get("code"), (inv.get("data") or {}).get("code"))

# ---------- 监考台夹具：最新一场 exam 活动 + 已分座未签到的场次 ----------
# 监考台默认选中 id 最大的 exam 活动，并用最新场次的座位做名册；场次保持 draft，
# 不发布就不会与学生已排的正式场次撞时间窗（发布才是排考冲突的触发点）。
stamp = datetime.now().strftime("%H%M%S")
room = call("POST", "/scj/exam/room", {
    "campus": "主校区", "building": "界面楼", "roomNo": "UI-" + stamp,
    "capacity": 60, "equipment": "PC", "status": "0"}, T["teacher"])
room_id = (room.get("data") or {}).get("id")
exam_title = "界面监考考试-" + stamp
exam_start = (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S")
exam_end = (datetime.now() + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S")
r = call("POST", "/scj/activity", {
    "courseId": 4, "classId": cls["id"], "title": exam_title, "kind": "exam",
    "startAt": exam_start, "endAt": exam_end, "durationMin": 90,
    "problems": [{"problemId": prob_id, "score": 100, "sortNo": 1}]}, T["teacher"])
exam_aid = r.get("data")
print("proctor activity", exam_aid, call("POST", "/scj/activity/%s/publish" % exam_aid, {}, T["teacher"]).get("code"))
r = call("POST", "/scj/exam/session", {
    "activityId": exam_aid, "roomId": room_id, "startAt": exam_start, "endAt": exam_end, "durationMin": 90}, T["teacher"])
exam_sid = (r.get("data") or {}).get("id")
print("proctor session", exam_sid, call("POST", "/scj/exam/session/%s/assign-seats" % exam_sid, {}, T["teacher"]).get("code"))

with open(".local/ui_fixture.json", "w", encoding="utf-8") as f:
    json.dump({"classId": cls["id"], "joinCode": "UI-JOIN-TEST", "activityId": aid, "problemId": prob_id,
               "problemTitle": prob_title, "title": title, "applyUser": apply_user,
               "inviteCode": (inv.get("data") or {}).get("code"),
               "proctorActivityId": exam_aid, "proctorSessionId": exam_sid}, f, ensure_ascii=False, indent=1)
print("fixture problem", prob_id, prob_title)
