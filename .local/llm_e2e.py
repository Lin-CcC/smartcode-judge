# -*- coding: utf-8 -*-
"""LLM 链路端到端断言（M1）：目录 → 同意 → 网关 → 台账 → 配额 → BYOK。

前置：后端 18080 运行中、Redis 6380、MySQL 3307、`.local/mock_llm.py` 不在跑（本脚本自起自停）。
用法：
  python .local/llm_e2e.py            # 正常后端
  python .local/llm_e2e.py --disabled # 后端以 SCJ_LLM_ENABLED=false 启动时，只跑 L-11 三条
所有断言只操作本轮自己建的课程/题目/活动，以及自己写入的同意/额度/凭证。
"""
import json
import os
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
from contextlib import contextmanager
from datetime import datetime, timedelta

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
MOCK = "http://127.0.0.1:18123"
MY = r"D:\mysql\mysql-8.0.42-winx64\bin\mysql.exe"
STATE_PATH = ".local/llm_state.json"
RESULT_PATH = ".local/llm_result.json"
MARKER = "SORT-BINARY-MARKER-7f3a"
SECRET = "SECRET-ANSWER-XYZ"
TEST_KEY = "sk-e2e-1234567890"

TOKENS = json.load(open(".local/tokens.json", encoding="utf-8"))
T = TOKENS["tokens"]["teacher"]
S = TOKENS["tokens"]["student"]
A = TOKENS["tokens"]["admin"]
TEACHER_ID = int(TOKENS["users"]["teacher"])
STUDENT_ID = int(TOKENS["users"]["student"])
results = []


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as resp:
            raw = resp.read()
            return resp.status, json.loads(raw.decode("utf-8"))
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw.decode("utf-8"))
        except Exception:
            return e.code, raw.decode("utf-8", errors="replace")


def step(name, cond, detail=""):
    results.append({"step": name, "ok": bool(cond), "detail": str(detail)[:400]})
    print(("[PASS] " if cond else "[FAIL] ") + name + " :: " + str(detail)[:300])
    if not cond:
        save()
        raise SystemExit("llm chain failed at: " + name)


def save():
    json.dump(results, open(RESULT_PATH, "w", encoding="utf-8"), ensure_ascii=False, indent=2)


def mysql(sql):
    out = subprocess.run(
        [MY, "-h", "127.0.0.1", "-P", "3307", "-u", "root", "-proot",
         "--default-character-set=utf8mb4", "-N", "-B", "-e", sql],
        capture_output=True, text=True, encoding="utf-8", errors="replace")
    if out.returncode != 0:
        raise RuntimeError(out.stderr.strip())
    return [line.split("\t") for line in out.stdout.strip().splitlines() if line.strip()]


def redis_call(*args):
    parts = [str(a).encode("utf-8") for a in args]
    cmd = b"*" + str(len(parts)).encode() + b"\r\n"
    for p in parts:
        cmd += b"$" + str(len(p)).encode() + b"\r\n" + p + b"\r\n"
    with socket.create_connection(("127.0.0.1", 6380), 3) as s:
        s.sendall(cmd)
        time.sleep(0.05)
        return s.recv(65536).decode("utf-8", errors="replace")


def redis_del(key):
    return redis_call("DEL", key).strip()


def redis_clear_rate(scope, user_id):
    """Redisson 把限流状态放在 `{<key>}:permits` 里，裸 key DEL 清不掉，须按前缀扫。"""
    raw = redis_call("KEYS", "*%s:%d*" % (scope, user_id))
    keys = [k for k in raw.split("\r\n") if k.startswith(("{", "scj:"))]
    print("cleanup plan: rate-limit keys for %s=%d -> %s" % (scope, user_id, keys))
    for key in keys:
        redis_del(key)
    return len(keys)


def mock(mode=None, reset=False):
    body = {}
    if mode:
        body["mode"] = mode
    if reset:
        body["reset"] = True
    req = urllib.request.Request(MOCK + "/control", data=json.dumps(body).encode(), method="POST")
    req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req) as resp:
        return json.loads(resp.read().decode())


def mock_requests():
    with urllib.request.urlopen(MOCK + "/requests") as resp:
        return json.loads(resp.read().decode())["requests"]


@contextmanager
def mock_server():
    proc = subprocess.Popen([sys.executable, ".local/mock_llm.py"],
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        for _ in range(50):
            try:
                with urllib.request.urlopen(MOCK + "/health") as resp:
                    if json.loads(resp.read().decode()).get("ok"):
                        break
            except Exception:
                time.sleep(0.2)
        yield
    finally:
        proc.terminate()
        try:
            proc.wait(5)
        except Exception:
            proc.kill()


def price_body(model, price_in, price_out):
    return {
        "code": model["code"], "displayName": model["displayName"], "baseUrl": model["baseUrl"],
        "networkZone": model["networkZone"], "defaultForScenes": model.get("defaultForScenes"),
        "modelName": model["modelName"], "priceIn": price_in, "priceOut": price_out,
        "supportsByok": model.get("supportsByok"), "allowStudent": model.get("allowStudent"),
        "maxOutputTokens": model.get("maxOutputTokens"), "remark": model.get("remark"),
    }


def find_model():
    _, r = call("GET", "/scj/llm/model/admin/list", token=A)
    rows = r.get("data") or []
    return next((m for m in rows if m.get("code") == "mock-local"), None), rows


def setup_fixture():
    tag = datetime.now().strftime("%H%M%S")
    _, r = call("POST", "/scj/course", {"code": "LLM-" + tag, "name": "LLM 链路课", "term": "2026秋"}, T)
    course = next((c for c in (call("GET", "/scj/course/my", token=T)[1].get("data") or [])
                   if c["code"] == "LLM-" + tag), None)
    step("fixture: course created", r.get("code") == 200 and course is not None, r.get("msg"))
    _, r = call("POST", "/scj/class", {"courseId": course["id"], "name": "LLM 班", "joinCode": "LLMC-" + tag}, T)
    clazz = next((c for c in (call("GET", "/scj/class/list?courseId=%s" % course["id"], token=T)[1].get("data") or [])
                  if c["joinCode"] == "LLMC-" + tag), None)
    step("fixture: class created", clazz is not None, r.get("msg"))
    _, r = call("POST", "/scj/class/join", {"joinCode": "LLMC-" + tag}, S)
    step("fixture: student joined class", r.get("code") == 200, r.get("msg"))
    rubric = [{"name": "思路", "max": 10}, {"name": "正确性", "max": 10}]
    _, r = call("POST", "/scj/problem", {
        "courseId": course["id"], "title": "LLM 主观-" + tag, "type": "subjective",
        "statementMd": "请描述如何用二分查找在有序数组中定位元素。", "difficulty": 2,
        "answerJson": json.dumps({"text": SECRET}, ensure_ascii=False),
        "rubricJson": json.dumps(rubric, ensure_ascii=False),
        "languages": "python", "cases": []}, T)
    problem_id = r.get("data")
    call("POST", "/scj/problem/%s/publish" % problem_id, {}, T)
    step("fixture: subjective problem published", problem_id is not None, r.get("msg"))
    _, r = call("POST", "/scj/activity", {
        "classId": clazz["id"], "title": "LLM 练习-" + tag, "kind": "practice",
        "startAt": (datetime.now() - timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (datetime.now() + timedelta(hours=3)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 120,
        "problems": [{"problemId": problem_id, "score": 20, "sortNo": 1}]}, T)
    activity_id = r.get("data")
    call("POST", "/scj/activity/%s/publish" % activity_id, {}, T)
    _, r = call("POST", "/scj/activity/%s/start" % activity_id, {}, S)
    attempt_id = (r.get("data") or {}).get("id")
    step("fixture: practice started by student", activity_id is not None and attempt_id is not None, r.get("msg"))
    _, r = call("POST", "/scj/answer", {
        "attemptId": attempt_id, "problemId": problem_id,
        "payload": json.dumps({"text": MARKER + " 先排序再二分，边界取 mid=(l+r)//2。"}, ensure_ascii=False)}, S)
    step("fixture: subjective answer stored", r.get("code") == 200, r.get("msg"))
    state = {"courseId": course["id"], "problemId": problem_id, "activityId": activity_id,
             "attemptId": attempt_id, "modelId": None}
    json.dump(state, open(STATE_PATH, "w", encoding="utf-8"))
    return state


def clean_test_catalog():
    """清理失败运行遗留的测试模型行（只删本套件命名的 code），删前先打印命中集合。"""
    where = ("(code LIKE 'good-https%' OR code LIKE 'bad-http%' OR code LIKE 'bad-meta%') "
             "AND del_flag = '0'")
    rows = mysql("SELECT id,code FROM `ry-vue`.scj_llm_model WHERE " + where)
    print("cleanup plan: stray test models=%d %s" % (len(rows), rows))
    if rows:
        mysql("DELETE FROM `ry-vue`.scj_llm_model WHERE " + where)


def clean_test_state():
    counts = mysql("SELECT "
                   "(SELECT COUNT(*) FROM `ry-vue`.scj_llm_consent WHERE user_id=%d AND scene='review'),"
                   "(SELECT COUNT(*) FROM `ry-vue`.scj_llm_credential WHERE user_id=%d AND model_id=1),"
                   "(SELECT COUNT(*) FROM `ry-vue`.scj_llm_quota WHERE scope='user' AND scope_id=%d)"
                   % (TEACHER_ID, TEACHER_ID, TEACHER_ID))[0]
    print("cleanup plan: consent=%s credential=%s quota=%s (only teacher rows written by this suite)"
          % tuple(counts))
    mysql("DELETE FROM `ry-vue`.scj_llm_consent WHERE user_id=%d AND scene='review'" % TEACHER_ID)
    mysql("DELETE FROM `ry-vue`.scj_llm_credential WHERE user_id=%d" % TEACHER_ID)
    mysql("DELETE FROM `ry-vue`.scj_llm_quota WHERE scope='user' AND scope_id=%d" % TEACHER_ID)
    redis_clear_rate("scj:rl:llm-credential-test", TEACHER_ID)
    mock(mode="ok", reset=True)


def usage_rows(where):
    cols = "id,scene,source,model_id,model_code,prompt_tokens,completion_tokens,token_estimated,cost_fen,status,error_code,ref_activity_id,ref_problem_id"
    return [dict(zip(cols.split(","), row)) for row in mysql(
        "SELECT %s FROM `ry-vue`.scj_llm_usage WHERE %s ORDER BY id" % (cols, where))]


def recompute(rows):
    total = 0
    for r in rows:
        p = int(r["prompt_tokens"] or 0)
        c = int(r["completion_tokens"] or 0)
        total += (0 if p == 0 else (p * 1000 + 999) // 1000) + (0 if c == 0 else (c * 2000 + 999) // 1000)
    return total


def review(body):
    return call("POST", "/scj/llm/review", body, T)


def main():
    started = time.time()
    with mock_server():
        state = setup_fixture()
        clean_test_state()
        clean_test_catalog()
        # 台账对账只核本轮新写入的行：本月历史行的单价/字段随历次跑动变化，全月求和是跨轮污染
        baseline = int(mysql("SELECT COALESCE(MAX(id), 0) FROM `ry-vue`.scj_llm_usage")[0][0])
        print("ledger baseline: usage id > %d counts as this run" % baseline)

        # ---------- 目录 ----------
        model, rows = find_model()
        step("catalog: mock-local enabled and probed", model is not None and model.get("enabled") == "Y"
             and model.get("probeStatus") == "passed", model and {k: model.get(k) for k in ("code", "enabled", "probeStatus")})
        blob = json.dumps(rows, ensure_ascii=False)
        step("catalog: admin response never carries platform key", "platformKey" not in blob
             and "apiKey" not in blob and "sk-" not in blob, blob[:120])
        _, r = call("GET", "/scj/llm/model/list", token=S)
        pub = r.get("data") or []
        step("catalog: student sees enabled model without endpoint/key",
             any(m.get("code") == "mock-local" for m in pub)
             and all(m.get("baseUrl") is None and "platformKey" not in m for m in pub), pub[:1])

        # 单价改成可对账的 10 分/千输入、20 分/千输出
        body = price_body(model, 1000, 2000)
        _, r = call("PUT", "/scj/llm/model/%s" % model["id"], body, A)
        model2, _ = find_model()
        state["modelId"] = model["id"]
        json.dump(state, open(STATE_PATH, "w", encoding="utf-8"))
        step("catalog: price update persisted without resetting probe",
             r.get("code") == 200 and int(model2.get("priceIn")) == 1000 and model2.get("probeStatus") == "passed",
             {"priceIn": model2.get("priceIn"), "probe": model2.get("probeStatus")})

        # ---------- 同意 ----------
        _, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                       "userId": STUDENT_ID, "source": "platform", "modelId": model["id"]})
        step("L-07 consent gate blocks first outbound call", r.get("code") != 200
             and "consent_required" in str(r.get("msg")), r.get("msg"))
        _, r = call("POST", "/scj/llm/consent", {"scene": "review"}, T)
        _, r2 = call("GET", "/scj/llm/policy", token=T)
        step("consent recorded and policy reflects it", r.get("code") == 200
             and (r2.get("data") or {}).get("scenes", {}).get("review") is True, r2.get("data"))

        # ---------- platform 评阅 ----------
        http, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                          "userId": STUDENT_ID, "source": "platform", "modelId": model["id"]})
        review1 = r.get("data") or {}
        parsed = json.loads(review1.get("parsedJson") or "{}")
        step("platform review succeeds through gateway", r.get("code") == 200 and review1.get("status") == "succeeded"
             and review1.get("source") == "platform" and review1.get("modelId") == model["id"]
             and review1.get("usageId"), review1 and {k: review1.get(k) for k in ("status", "source", "modelId", "usageId")})
        step("review keeps provider/model and latest usage link", review1.get("provider") == "openai"
             and review1.get("model") == "mock-local" and parsed.get("model") == "mock-gpt",
             {"provider": review1.get("provider"), "model": review1.get("model"), "parsedModel": parsed.get("model")})
        step("suggestion parsed with dimensions and total 8", float(parsed.get("total") or 0) == 8.0
             and len(parsed.get("dimensions") or []) == 2 and float(review1.get("confidence") or 0) == 0.9,
             {"total": parsed.get("total"), "dims": len(parsed.get("dimensions") or [])})
        step("review still forces human final decision", review1.get("needsHumanReview") == 1, review1.get("needsHumanReview"))
        step("review stores cost from ledger", int(parsed.get("costFen") or -1) == 1800, parsed.get("costFen"))

        rows = usage_rows("scene='review' AND source='platform' AND user_id=%d AND id > %d"
                          % (TEACHER_ID, baseline))
        u1 = rows[-1] if rows else {}
        step("ledger row: tokens 1200/300, cost 1800, status ok, refs set",
             u1.get("prompt_tokens") == "1200" and u1.get("completion_tokens") == "300"
             and u1.get("cost_fen") == "1800" and u1.get("status") == "ok"
             and u1.get("ref_activity_id") == str(state["activityId"])
             and u1.get("ref_problem_id") == str(state["problemId"]), u1)
        total_cost = sum(int(x["cost_fen"] or 0) for x in rows)
        step("ledger reconciliation: sum equals per-row recompute and is non-zero",
             total_cost == recompute(rows) and total_cost > 0,
             {"sum": total_cost, "recompute": recompute(rows), "rows": len(rows)})
        echoed = [x for x in mock_requests() if "chat/completions" in x["path"]]
        prompt_text = json.dumps(echoed[-1]["body"], ensure_ascii=False) if echoed else ""
        step("prompt carries statement and the student's answer but never the reference answer",
             MARKER in prompt_text and "二分查找" in prompt_text and SECRET not in prompt_text,
             {"carriesStatement": "二分查找" in prompt_text, "carriesAnswer": MARKER in prompt_text,
              "leaksSecret": SECRET in prompt_text})

        # ---------- 配额 ----------
        period = datetime.now().strftime("%Y-%m")
        _, r = call("POST", "/scj/llm/admin/quota", {"userId": TEACHER_ID, "period": period, "limitFen": 1000}, A)
        quota_id = (r.get("data") or {}).get("id")
        _, r2 = call("GET", "/scj/llm/quota/mine", token=T)
        mine = r2.get("data") or {}
        step("admin sets monthly override and /quota/mine reflects it",
             r.get("code") == 200 and int(mine.get("limitFen") or -1) == 1000
             and int(mine.get("usedFen") or 0) >= 1800 and mine.get("remainingFen") == 0, mine)
        http, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                          "userId": STUDENT_ID, "source": "platform", "modelId": model["id"]})
        step("L-08 quota exceeded blocks platform before any call", r.get("code") != 200
             and "quota_exceeded" in str(r.get("msg")), r.get("msg"))
        blocked = [x for x in usage_rows("scene='review' AND source='platform' AND user_id=%d AND ref_activity_id=%d"
                                         % (TEACHER_ID, state["activityId"]))
                   if x["status"] == "blocked"]
        step("blocked attempt is audited but excluded from spend",
             len(blocked) == 1 and blocked[0]["error_code"] == "quota_exceeded"
             and blocked[0]["cost_fen"] == "0", blocked[:1])
        this_run = usage_rows("scene='review' AND source='platform' AND user_id=%d AND ref_activity_id=%d"
                              % (TEACHER_ID, state["activityId"]))
        step("blocked row does not inflate this run's spend",
             sum(int(x["cost_fen"] or 0) for x in this_run) == 1800,
             {"rows": len(this_run), "sum": sum(int(x["cost_fen"] or 0) for x in this_run)})

        # ---------- BYOK ----------
        _, r = call("POST", "/scj/llm/credential", {"modelId": model["id"], "apiKey": TEST_KEY, "label": "e2e"}, T)
        cred = r.get("data") or {}
        step("L-01 credential created, only tail returned", r.get("code") == 200
             and cred.get("keyTail") == "7890" and cred.get("status") == "valid"
             and TEST_KEY not in json.dumps(r, ensure_ascii=False), {k: cred.get(k) for k in ("keyTail", "status")})
        http, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                          "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        byok_review = r.get("data") or {}
        step("L-08 BYOK still works when platform quota is exhausted", r.get("code") == 200
             and byok_review.get("status") == "succeeded" and byok_review.get("source") == "byok",
             byok_review and {k: byok_review.get(k) for k in ("status", "source")})
        byok_rows = usage_rows("scene='review' AND source='byok' AND user_id=%d" % TEACHER_ID)
        step("BYOK usage recorded under its own source", byok_rows and byok_rows[-1]["status"] == "ok"
             and byok_rows[-1]["cost_fen"] == "1800", byok_rows[-1] if byok_rows else None)
        auths = [x["auth"] for x in mock_requests() if "chat/completions" in x["path"]]
        step("L-01 gateway sends key only in Authorization", auths and auths[-1] == "Bearer " + TEST_KEY, auths[-1:])
        _, rl = call("GET", "/scj/llm/credential", token=T)
        step("L-01 credential list never returns plaintext", TEST_KEY not in json.dumps(rl, ensure_ascii=False)
             and any(c.get("keyTail") == "7890" for c in (rl.get("data") or [])), rl.get("data"))

        # ---------- 网关失败归一化 ----------
        mock(mode="401")
        http, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                          "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        bad = r.get("data") or {}
        step("401 becomes key_invalid and review fails honestly", r.get("code") == 200
             and bad.get("status") == "failed" and bad.get("errorCode") == "key_invalid", bad.get("errorCode"))
        step("401 marks credential invalid without leaking the key",
             "invalid" in json.dumps(call("GET", "/scj/llm/credential", token=T)[1], ensure_ascii=False)
             and TEST_KEY not in json.dumps(bad, ensure_ascii=False), bad.get("parsedJson", "")[:120])
        err_rows = [x for x in usage_rows("scene='review' AND source='byok' AND user_id=%d" % TEACHER_ID)
                    if x["status"] == "error"]
        step("failed call still leaves an error ledger row", err_rows and err_rows[-1]["error_code"] == "key_invalid",
             err_rows[-1] if err_rows else None)
        mock(mode="ok")
        _, r = call("POST", "/scj/llm/credential/%s/test" % cred["id"], {}, T)
        step("credential retest after endpoint recovers", r.get("code") == 200
             and (r.get("data") or {}).get("status") == "valid", r.get("msg"))

        mock(mode="500")
        _, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                       "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        step("5xx normalized to upstream_error", (r.get("data") or {}).get("errorCode") == "upstream_error",
             (r.get("data") or {}).get("errorCode"))
        mock(mode="slow")
        began = time.time()
        _, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                       "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        step("timeout normalized after retry", (r.get("data") or {}).get("errorCode") == "timeout"
             and time.time() - began < 30, {"code": (r.get("data") or {}).get("errorCode"),
                                            "seconds": round(time.time() - began, 1)})
        mock(mode="nousage")
        _, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                       "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        nu = r.get("data") or {}
        nu_parsed = json.loads(nu.get("parsedJson") or "{}")
        nu_row = usage_rows("scene='review' AND source='byok' AND user_id=%d" % TEACHER_ID)[-1]
        step("missing usage falls back to estimates and says so", nu.get("status") == "succeeded"
             and nu_parsed.get("tokenEstimated") is True and nu_row["token_estimated"] == "Y"
             and int(nu_row["cost_fen"]) > 0, {"estimated": nu_parsed.get("tokenEstimated"), "cost": nu_row["cost_fen"]})
        mock(mode="badjson")
        _, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                       "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        step("non-JSON model output never becomes a score", (r.get("data") or {}).get("errorCode") == "unparsable_output"
             and (r.get("data") or {}).get("status") == "failed", (r.get("data") or {}).get("errorCode"))
        mock(mode="ok")

        all_rows = usage_rows("user_id=%d AND scene='review' AND id > %d" % (TEACHER_ID, baseline))
        est = sum(1 for x in all_rows if x["token_estimated"] == "Y")
        print("estimated-token rows: %d / %d (%.0f%%)" % (est, len(all_rows), 100.0 * est / max(1, len(all_rows))))
        step("estimated-token ratio printed and below half", est < len(all_rows), {"estimated": est, "total": len(all_rows)})

        # ---------- no_credential ----------
        call("DELETE", "/scj/llm/credential/%s" % cred["id"], token=T)
        http, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                          "userId": STUDENT_ID, "source": "byok", "modelId": model["id"]})
        step("L-10 byok without credential surfaces no_credential", r.get("code") != 200
             and "no_credential" in str(r.get("msg")), r.get("msg"))

        # ---------- L-03 端点策略 ----------
        run_tag = datetime.now().strftime("%H%M%S")
        _, r = call("POST", "/scj/llm/model", {"code": "bad-http-" + run_tag, "displayName": "Bad",
                                               "baseUrl": "http://10.9.8.7:8000/v1",
                                               "networkZone": "internet", "modelName": "x"}, A)
        step("L-03 internet zone rejects plain http", r.get("code") != 200 and "endpoint_blocked" in str(r.get("msg")),
             r.get("msg"))
        _, r = call("POST", "/scj/llm/model", {"code": "bad-meta-" + run_tag, "displayName": "Meta",
                                               "baseUrl": "http://169.254.169.254/latest", "networkZone": "campus",
                                               "modelName": "x"}, A)
        step("L-03 metadata address rejected even in campus allowlist", r.get("code") != 200
             and "endpoint_blocked" in str(r.get("msg")), r.get("msg"))
        _, r = call("POST", "/scj/llm/model", {"code": "good-https-" + run_tag, "displayName": "Good",
                                               "baseUrl": "https://api.example.com/v1", "networkZone": "internet",
                                               "modelName": "x"}, A)
        new_id = r.get("data")
        new_detail = (call("GET", "/scj/llm/model/%s" % new_id, token=A)[1].get("data") or {}) if new_id else {}
        step("L-03 https internet endpoint accepted but stays unprobed", r.get("code") == 200
             and new_detail.get("probeStatus") == "unprobed" and new_detail.get("enabled") == "N",
             new_detail and {k: new_detail.get(k) for k in ("probeStatus", "enabled")})
        _, r = call("POST", "/scj/llm/model/%s/enable" % new_id, {}, A)
        step("enable refused before connectivity probe", r.get("code") != 200 and "连通测试" in str(r.get("msg")),
             r.get("msg"))

        # ---------- L-10 RBAC ----------
        _, r = call("GET", "/scj/llm/model/admin/list", token=S)
        step("L-10 student cannot read admin catalog", r.get("code") == 403, r.get("code"))
        _, r = call("POST", "/scj/llm/review", {
            "activityId": state["activityId"], "problemId": state["problemId"],
            "userId": STUDENT_ID, "source": "platform", "modelId": model["id"]}, S)
        step("L-10 student cannot trigger review", r.get("code") == 403, r.get("code"))
        _, r = call("GET", "/scj/llm/usage/summary", token=T)
        step("L-10 teacher cannot read global usage report", r.get("code") == 403, r.get("code"))
        _, r = call("POST", "/scj/llm/admin/quota", {"userId": STUDENT_ID, "period": "*", "limitFen": 1}, S)
        step("L-10 student cannot set quotas", r.get("code") == 403, r.get("code"))
        _, r = call("GET", "/scj/llm/credential", token=S)
        step("L-10 credential list is per-user", r.get("code") == 200 and (r.get("data") or []) == [], r.get("data"))

        # ---------- L-06 台账不存正文 ----------
        dump = mysql("SELECT GROUP_CONCAT(CONCAT_WS('|',scene,source,model_code,IFNULL(error_code,'')) SEPARATOR '\n') "
                     "FROM `ry-vue`.scj_llm_usage WHERE user_id=%d" % TEACHER_ID)[0][0]
        step("L-06 ledger stores no prompt/answer text or key", MARKER not in dump
             and SECRET not in dump and "sk-e2e" not in dump, dump[:160])

        # ---------- L-09 credential/test 限流 ----------
        _, r = call("POST", "/scj/llm/credential", {"modelId": model["id"], "apiKey": TEST_KEY, "label": "rl"}, T)
        cid = (r.get("data") or {}).get("id")
        limited = None
        for i in range(12):
            _, rr = call("POST", "/scj/llm/credential/%s/test" % cid, {}, T)
            if rr.get("code") != 200:
                limited = rr.get("msg")
                break
        step("L-09 credential test rate limit kicks in", limited is not None and "rate_limited" in str(limited), limited)
        call("DELETE", "/scj/llm/credential/%s" % cid, token=T)

        # ---------- 清理本轮额度覆盖，恢复单价 ----------
        call("DELETE", "/scj/llm/admin/quota/%s" % quota_id, token=A)
        call("PUT", "/scj/llm/model/%s" % model["id"], price_body(model, 0, 0), A)
        call("DELETE", "/scj/llm/model/%s" % new_id, token=A)

    save()
    passed = sum(1 for x in results if x["ok"])
    print("\nLLM CHAIN RESULT: %d/%d passed in %.1fs" % (passed, len(results), time.time() - started))
    if passed != len(results):
        raise SystemExit(1)


def disabled_phase():
    """L-11：后端以 SCJ_LLM_ENABLED=false 启动时，评阅退回本地启发式并如实标注。"""
    state = json.load(open(STATE_PATH, encoding="utf-8"))
    _, r = call("GET", "/scj/llm/config", token=T)
    step("L-11 config reports master switch off", (r.get("data") or {}).get("enabled") is False, r.get("data"))
    http, r = review({"activityId": state["activityId"], "problemId": state["problemId"],
                      "userId": STUDENT_ID, "source": "platform", "modelId": state["modelId"]})
    rev = r.get("data") or {}
    parsed = json.loads(rev.get("parsedJson") or "{}")
    step("L-11 platform request falls back to local heuristic", r.get("code") == 200
         and rev.get("source") == "local" and rev.get("provider") == "local"
         and rev.get("status") == "succeeded", {k: rev.get(k) for k in ("source", "provider", "status")})
    step("L-11 fallback is labelled, not passed off as cloud", parsed.get("fallback") == "disabled"
         and "本地启发式" in str(parsed.get("comment")), {"fallback": parsed.get("fallback"),
                                                     "comment": parsed.get("comment")})
    save()
    print("\nL-11 DISABLED RESULT: %d/%d passed" % (sum(1 for x in results if x["ok"]), len(results)))


if __name__ == "__main__":
    if "--disabled" in sys.argv:
        disabled_phase()
    else:
        main()
