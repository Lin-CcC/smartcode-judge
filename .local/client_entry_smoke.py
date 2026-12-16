# -*- coding: utf-8 -*-
"""P0 双通道入场冒烟：二维码授权 + 一次性考试密码 + 心跳/上报/结束。"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
META = json.load(open(".local/tokens.json", encoding="utf-8"))
TOKENS = META["tokens"]
STUDENT_ID = META["users"]["student"]
ACTIVITY_ID = int(os.environ.get("ACTIVITY_ID", "133"))
ROOM_ID = int(os.environ.get("ROOM_ID", "32"))
CONSENT = "2026-10-29-v1"
DEVICE_A = "a1" * 32
DEVICE_B = "b2" * 32
results = []


def call(method, path, body=None, token=None, client_token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    if client_token:
        req.add_header("X-SCJ-Client-Token", client_token)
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
    results.append({"step": name, "ok": bool(cond), "detail": detail})
    print(("[PASS] " if cond else "[FAIL] ") + name + " :: " + json.dumps(detail, ensure_ascii=False)[:400])
    if not cond:
        with open(".local/client_entry_result.json", "w", encoding="utf-8") as f:
            json.dump(results, f, ensure_ascii=False, indent=2)
        raise SystemExit("smoke failed at: " + name)


def main():
    t = TOKENS["teacher"]
    s = TOKENS["student"]
    now = datetime.now()
    start_at = (now - timedelta(seconds=30)).strftime("%Y-%m-%d %H:%M:%S")
    end_at = (now + timedelta(minutes=80)).strftime("%Y-%m-%d %H:%M:%S")

    # ---- 0. setup: session + seats + publish + client_required + entry codes
    reuse = os.environ.get("SESSION_ID")
    if reuse:
        sid = int(reuse)
        print("reuse session", sid)
    else:
        http, r = call("POST", "/scj/exam/session", {
            "activityId": ACTIVITY_ID, "roomId": ROOM_ID, "startAt": start_at, "endAt": end_at, "durationMin": 90}, t)
        step("create exam session", r.get("code") == 200 and r.get("data", {}).get("id"), r)
        sid = r["data"]["id"]

    if not reuse:
        http, r = call("POST", "/scj/exam/session/%s/assign-seats" % sid, token=t)
        step("assign seats", r.get("code") == 200 and r.get("data", 0) >= 1, r)

        http, r = call("POST", "/scj/exam/session/%s/publish" % sid, token=t)
        step("publish session", r.get("code") == 200 and r["data"]["status"] == "published", r)

    # 正式场次开考前必须先签到；幂等，重复跑同一场次不会重复写签到时间
    http, r = call("POST", "/scj/exam/checkin", {"sessionId": sid}, token=s)
    step("student check-in", r.get("code") == 200 and r["data"]["status"] == "checked_in", r)

    http, r = call("POST", "/scj/exam/session/%s/client-required" % sid, {"required": True}, token=t)
    step("enable client_required", r.get("code") == 200 and r["data"]["clientRequired"] == "1", r)

    http, r = call("POST", "/scj/exam/session/%s/entry-codes" % sid, {}, token=t)
    step("generate entry codes", r.get("code") == 200 and r.get("data", {}).get("created", 0) >= 1, r)
    codes = r["data"]["codes"]
    mine = next(c for c in codes if c["userId"] == STUDENT_ID)
    password = mine["code"]
    step("entry code format", re.fullmatch(r"[A-HJ-NP-Z2-9]{8}", password) is not None, mine)

    # ---- 1. QR channel
    http, r = call("POST", "/scj/proctor/client/entry/start", {
        "activityId": ACTIVITY_ID, "deviceId": DEVICE_A, "clientVersion": "0.1.0-p0",
        "osVersion": "Windows 10", "consentVersion": CONSENT}, s)
    step("client start pending", r.get("code") == 200 and r["data"]["status"] == "pending", r)
    data = r["data"]
    ticket, qr1 = data["entryTicket"], data["qrToken"]
    step("ticket/qr shape", len(ticket) == 32 and len(qr1) == 32 and data["sessionId"] == sid, data)
    step("entry modes", data["entryModes"] == ["qr", "password"] and data["consentVersion"] == CONSENT, data["entryModes"])
    expected_start = int(datetime.strptime(start_at, "%Y-%m-%d %H:%M:%S").timestamp() * 1000)
    expected_end = int(datetime.strptime(end_at, "%Y-%m-%d %H:%M:%S").timestamp() * 1000)
    step("entry carries waiting-room window",
         isinstance(data.get("sessionStartAt"), int) and abs(data["sessionStartAt"] - expected_start) <= 1000
         and isinstance(data.get("sessionEndAt"), int) and abs(data["sessionEndAt"] - expected_end) <= 1000
         and isinstance(data.get("serverTime"), int) and abs(data["serverTime"] - int(time.time() * 1000)) < 60000,
         {"title": data.get("activityTitle"), "start": data.get("sessionStartAt"),
          "end": data.get("sessionEndAt"), "serverTime": data.get("serverTime")})

    http, r = call("POST", "/scj/activity/%s/start" % ACTIVITY_ID, token=s)
    step("web start blocked while pending", r.get("code") != 200 and "客户端" in str(r.get("msg")), r)

    http, r = call("GET", "/scj/proctor/entry/preview?token=" + qr1, token=s)
    step("student cannot preview qr", r.get("code") == 403, r)

    http, r = call("GET", "/scj/proctor/entry/preview?token=" + qr1, token=t)
    step("teacher preview pending", r.get("code") == 200 and r["data"]["status"] == "pending"
         and r["data"]["seatNo"], r)

    http, r = call("POST", "/scj/proctor/client/entry/refresh-qr", {"entryTicket": ticket}, token=s)
    step("refresh qr rotates", r.get("code") == 200 and r["data"]["qrToken"] != qr1, r)
    qr2 = r["data"]["qrToken"]

    http, r = call("GET", "/scj/proctor/entry/preview?token=" + qr1, token=t)
    step("old qr expired", r.get("code") != 200 and "过期" in str(r.get("msg")), r)

    http, r = call("POST", "/scj/proctor/entry/authorize", {"token": qr2, "action": "approve"}, token=t)
    step("teacher authorize", r.get("code") == 200 and r["data"]["status"] == "authorized"
         and "clientToken" not in r["data"], r)

    http, r = call("POST", "/scj/proctor/entry/authorize", {"token": qr2, "action": "approve"}, token=t)
    step("repeat scan rejected as handled", r.get("code") != 200 and "已处理" in str(r.get("msg")), r)

    http, r = call("GET", "/scj/proctor/client/entry/status?entryTicket=" + ticket, token=s)
    step("student status authorized", r.get("code") == 200 and r["data"]["status"] == "authorized", r)
    step("authorized status keeps the same window",
         r["data"].get("sessionStartAt") == data.get("sessionStartAt")
         and r["data"].get("sessionEndAt") == data.get("sessionEndAt"), r["data"])
    token1 = r["data"]["clientToken"]
    step("client token shape", isinstance(token1, str) and len(token1) == 48, {"len": len(token1 or "")})

    http, r = call("POST", "/scj/proctor/client/heartbeat", {
        "seq": 1, "fullscreen": True, "monitorCount": 1, "foregroundCategory": "exam",
        "clockSkewMs": 12, "matchedRules": []}, token=s, client_token=token1)
    step("heartbeat ok", r.get("code") == 200 and r["data"]["command"] == "none", r)

    http, r = call("POST", "/scj/proctor/client/report", {"events": [
        {"type": "client_remote", "ruleId": "remote.todesk", "processName": "ToDesk.exe",
         "category": "remote", "occurredAt": int(time.time() * 1000), "count": 1},
        {"type": "client_focus", "occurredAt": int(time.time() * 1000), "count": 2}]}, s, token1)
    step("report accepted", r.get("code") == 200 and r["data"]["accepted"] == 2, r)

    http, r = call("POST", "/scj/proctor/client/report", {"events": [
        {"type": "client_remote", "ruleId": "remote.todesk", "category": "remote"}]}, s, token1)
    step("report dedupe", r.get("code") == 200 and r["data"]["suppressed"] == 1, r)

    http, r = call("POST", "/scj/proctor/client/report", {"events": [
        {"type": "client_vm", "ruleId": "vm.vmware", "category": "vm"}]}, s, token1)
    step("report rejected by 30s dedupe? no, different rule", r.get("code") == 200 and r["data"]["accepted"] == 1, r)

    http, r = call("GET", "/scj/proctor/client/status?activityId=%s" % ACTIVITY_ID, token=t)
    row = next((x for x in r.get("data", []) if x["userId"] == STUDENT_ID), None)
    step("teacher sees critical risk/online", row is not None and row["riskLevel"] == "critical"
         and row["clientOnline"] is True and row["entryMode"] == "qr", row)

    http, r = call("POST", "/scj/proctor/client/heartbeat", {"seq": 2}, token=s, client_token="deadbeef")
    step("bad client token rejected", r.get("code") != 200, r)

    http, r = call("POST", "/scj/proctor/client/end", {"reason": "submit"}, token=s, client_token=token1)
    step("client end", r.get("code") == 200 and r["data"]["status"] == "ended", r)

    http, r = call("POST", "/scj/proctor/client/heartbeat", {"seq": 3}, token=s, client_token=token1)
    step("revoked token rejected after end", r.get("code") != 200, r)

    # ---- 2. password channel
    http, r = call("POST", "/scj/proctor/client/entry/start", {
        "activityId": ACTIVITY_ID, "deviceId": DEVICE_A, "clientVersion": "0.1.0-p0",
        "osVersion": "Windows 10", "consentVersion": CONSENT}, s)
    step("re-entry after end is pending", r.get("code") == 200 and r["data"]["status"] == "pending", r)
    ticket2 = r["data"]["entryTicket"]

    http, r = call("POST", "/scj/proctor/client/entry/password", {
        "entryTicket": ticket2, "password": "ZZZZZZZZ"}, s)
    step("wrong password rejected", r.get("code") != 200, r)

    http, r = call("POST", "/scj/proctor/client/entry/password", {
        "entryTicket": ticket2, "password": password}, s)
    step("password login authorized", r.get("code") == 200 and r["data"]["status"] == "authorized", r)
    token2 = r["data"]["clientToken"]

    http, r = call("GET", "/scj/proctor/client/entry/status?entryTicket=" + ticket2, token=s)
    step("password reuses delivery token", r.get("code") == 200 and r["data"]["status"] == "authorized", r)

    http, r = call("POST", "/scj/proctor/client/entry/password", {
        "entryTicket": ticket2, "password": password}, s)
    step("used password cannot be reused", r.get("code") != 200 and "不能使用" in str(r.get("msg")), r)

    # gate passes now that authorized
    http, r = call("POST", "/scj/activity/%s/start" % ACTIVITY_ID, token=s)
    step("web start allowed after authorization", r.get("code") == 200, r)

    # device change while authorized -> tamper + pending
    http, r = call("POST", "/scj/proctor/client/entry/start", {
        "activityId": ACTIVITY_ID, "deviceId": DEVICE_B, "clientVersion": "0.1.0-p0",
        "osVersion": "Windows 11", "consentVersion": CONSENT}, s)
    step("device change revokes to pending", r.get("code") == 200 and r["data"]["status"] == "pending", r)

    http, r = call("POST", "/scj/proctor/client/heartbeat", {"seq": 4}, token=s, client_token=token2)
    step("old device token revoked", r.get("code") != 200, r)

    http, r = call("POST", "/scj/activity/%s/start" % ACTIVITY_ID, token=s)
    step("web start blocked again after device change", r.get("code") != 200 and "客户端" in str(r.get("msg")), r)

    # ---- 3. client_required=0 keeps legacy web flow
    http, r = call("POST", "/scj/exam/session/%s/client-required" % sid, {"required": False}, token=t)
    step("disable client_required", r.get("code") == 200 and r["data"]["clientRequired"] == "0", r)

    http, r = call("POST", "/scj/activity/%s/start" % ACTIVITY_ID, token=s)
    step("web start works when client_required=0", r.get("code") == 200, r)

    # 收尾归档本场次：已发布场次会参与后续排考冲突校验，留着会挡下一轮冒烟/回归
    http, r = call("POST", "/scj/exam/session/%s/close" % sid, {}, t)
    step("close session after smoke", r.get("code") == 200 and r["data"]["status"] == "closed", r)

    with open(".local/client_entry_result.json", "w", encoding="utf-8") as f:
        json.dump({"sessionId": sid, "steps": results}, f, ensure_ascii=False, indent=2)
    print("\nALL %d STEPS PASSED (session %s)" % (len(results), sid))


if __name__ == "__main__":
    main()
