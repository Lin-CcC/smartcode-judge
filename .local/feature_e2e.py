# -*- coding: utf-8 -*-
"""多班发布 / 跨教师题库 / 函数题 / memoryKb 的端到端验收。

独立成文件而不是塞进 chain_e2e.py：本夹具自建课程、两个班、函数题与客观题，
混进主链会污染那批断言的既有前置数据。
需要后端为新 jar（多班 classIds、函数题模板、样例回调透传 memoryKb）+ 运行中的 Judge Worker。
"""
import json
import sys
import time
import urllib.error
import urllib.request

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
TOKENS = json.load(open(".local/tokens.json", encoding="utf-8"))["tokens"]
T = TOKENS["teacher"]
T2 = TOKENS["teacher2"]
S = TOKENS["student"]
OUT = TOKENS["outsider"]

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
        return e.code, json.loads(e.read().decode())


def step(name, cond, detail):
    results.append((("PASS" if cond else "FAIL"), name, detail))
    print("%-4s %s%s" % ("PASS" if cond else "FAIL", name,
                         "" if cond else "  :: " + json.dumps(detail, ensure_ascii=False, default=str)[:240]))


def new_id(resp):
    data = resp.get("data")
    if isinstance(data, dict):
        return data.get("id")
    return data


def find(rows, title):
    return next((x for x in rows or [] if x.get("title") == title), None)


def poll_sample(run_id, timeout=90):
    deadline = time.time() + timeout
    last = {}
    while time.time() < deadline:
        _, r = call("GET", "/scj/submission/sample/" + run_id, token=S)
        last = r.get("data") or {}
        if last.get("status") == "finished":
            return last
        time.sleep(1)
    return last


def main():
    tag = str(int(time.time()))
    start = time.strftime("%Y-%m-%d %H:%M:%S")
    end = time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(time.time() + 7200))

    # ---- 1. 课程 + 两个教学班 ----
    _, r = call("POST", "/scj/course", {"code": "FEAT-" + tag, "name": "验收课程 " + tag,
                                        "languages": "python"}, T)
    course_id = new_id(r)
    step("1a 建课程", r.get("code") == 200 and course_id, r)

    _, r = call("POST", "/scj/class", {"courseId": course_id, "name": "一班" + tag, "joinCode": "FA" + tag}, T)
    k1 = new_id(r)
    _, r = call("POST", "/scj/class", {"courseId": course_id, "name": "二班" + tag, "joinCode": "FB" + tag}, T)
    k2 = new_id(r)
    step("1b 建两个教学班", k1 and k2, {"k1": k1, "k2": k2})

    _, info = call("GET", "/system/user/getInfo", token=S)
    student_id = (info.get("data") or {}).get("user", {}).get("userId")
    _, r = call("POST", "/scj/class/%s/members" % k1, {"userIds": [str(student_id)]}, T)
    step("1c 学生只进一班", r.get("code") == 200, r)

    # ---- 2. 函数题 + 客观题 ----
    function_template = ("import sys\n\n"
                         "def solve(a, b):\n"
                         "{{code}}\n\n"
                         "parts = sys.stdin.readline().split()\n"
                         "print(solve(int(parts[0]), int(parts[1])))\n")
    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "FEAT 函数题 " + tag, "type": "programming",
        "difficulty": 2, "statementMd": "实现 solve(a, b) 返回两数之和。",
        "inputSpec": "一行两个整数", "outputSpec": "一个整数", "sampleJson": "[]",
        "languages": "python,java", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "functionTemplate": function_template, "functionLanguage": "python",
        "cases": [{"inputData": "1 2\n", "expectedOutput": "3\n", "score": 100,
                   "sortNo": 1, "sampleFlag": "Y"}]}, T)
    fp_id = new_id(r)
    step("2a 建函数题", r.get("code") == 200 and fp_id, r)

    _, r = call("GET", "/scj/problem/" + str(fp_id), token=T)
    fp = r.get("data") or {}
    step("2b 函数题回读模板与单一语言",
         "{{code}}" in (fp.get("functionTemplate") or "") and fp.get("languages") == "python"
         and fp.get("functionLanguage") == "python", fp)
    call("POST", "/scj/problem/%s/publish" % fp_id, {}, T)

    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "FEAT 客观题 " + tag, "type": "single",
        "difficulty": 1, "statementMd": "选 A", "sampleJson": "[]", "languages": "python",
        "optionsJson": '[{"key":"A","text":"甲"},{"key":"B","text":"乙"}]',
        "answerJson": '{"key":"A"}', "timeLimitMs": 1000, "memoryLimitMb": 128,
        "cases": []}, T)
    op_id = new_id(r)
    call("POST", "/scj/problem/%s/publish" % op_id, {}, T)
    step("2c 建客观题并发布", op_id is not None, r)

    # ---- 3. 多班发布 ----
    _, r = call("POST", "/scj/activity", {
        "courseId": course_id, "classIds": [k1, k2],
        "title": "FEAT 多班卷 " + tag, "kind": "practice",
        "startAt": start, "endAt": end, "durationMin": 60,
        "problems": [{"problemId": fp_id, "score": 100, "sortNo": 1}]}, T)
    activity_id = new_id(r)
    step("3a 一次发布到两个班", r.get("code") == 200 and activity_id, r)

    _, r = call("POST", "/scj/activity/%s/publish" % activity_id, {}, T)
    step("3b 活动发布成功", r.get("code") == 200, r)

    _, r = call("GET", "/scj/activity/list?courseId=%s&pageSize=100" % course_id, token=T)
    row = next((x for x in (r.get("rows") or []) if x.get("id") == activity_id), None)
    step("3c 列表回填两个班与班名",
         row is not None and len(row.get("classIds") or []) == 2
         and len(row.get("classNames") or []) == 2, row)

    # ---- 4. 班级可见性 ----
    _, r = call("GET", "/scj/activity/my", token=S)
    step("4a 一班学生能看到活动", any(x.get("id") == activity_id for x in (r.get("data") or [])), r)
    _, r = call("GET", "/scj/activity/my", token=OUT)
    step("4b 非本班学生看不到活动", not any(x.get("id") == activity_id for x in (r.get("data") or [])), r)

    # ---- 5. 函数题自测（模板拼接在服务端完成） ----
    _, r = call("POST", "/scj/activity/%s/start" % activity_id, {}, S)
    attempt = r.get("data") or {}
    step("5a 学生开考拿到 attempt", r.get("code") == 200 and attempt.get("id"), r)

    _, r = call("POST", "/scj/submission/sample", {
        "attemptId": attempt.get("id"), "problemId": fp_id, "language": "python",
        "sourceCode": "    return a + b\n"}, S)
    run_id = (r.get("data") or {}).get("runId")
    step("5b 函数题样例自测受理", r.get("code") == 200 and run_id, r)

    sample = poll_sample(run_id)
    step("5c 自测完成", sample.get("status") == "finished", sample)
    step("5d 函数体拼接后判 AC", sample.get("verdict") == "AC", sample.get("verdict"))
    cases = sample.get("cases") or []
    step("5e 样例输出为 3", cases and "3" in str(cases[0].get("output")), cases)
    kb = (cases[0].get("memoryKb") if cases else None) or 0
    step("5f 样例回调带真实 memoryKb", kb > 0, kb)

    # ---- 6. 跨教师：共享题库只读 + 引用他人已发布题 ----
    _, r = call("GET", "/scj/problem/list?courseId=%s&pageSize=100" % course_id, token=T2)
    rows = r.get("rows") or []
    foreign = next((x for x in rows if x.get("id") == op_id), None)
    step("6a 教师2 能看到他人已发布题", foreign is not None, [x.get("id") for x in rows][:10])
    step("6b 列表里他人客观题标答被抹掉", foreign is not None and foreign.get("answerJson") is None,
         foreign and foreign.get("answerJson"))

    _, r = call("GET", "/scj/problem/" + str(op_id), token=T2)
    detail = r.get("data") or {}
    step("6c 详情里他人标答被抹掉", r.get("code") == 200 and detail.get("answerJson") is None,
         {"code": r.get("code"), "answer": detail.get("answerJson")})

    _, r = call("PUT", "/scj/problem", {"id": op_id, "courseId": course_id,
                                        "title": "FEAT 客观题 " + tag, "type": "single",
                                        "statementMd": "选 A", "languages": "python",
                                        "optionsJson": "[]", "answerJson": '{"key":"B"}',
                                        "sampleJson": "[]", "cases": []}, T2)
    step("6d 教师2 不能改他人题目", r.get("code") != 200, r)

    _, r = call("POST", "/scj/course", {"code": "FEAT2-" + tag, "name": "教师2课程 " + tag,
                                        "languages": "python"}, T2)
    c2 = new_id(r)
    _, r = call("POST", "/scj/class", {"courseId": c2, "name": "三班" + tag, "joinCode": "FC" + tag}, T2)
    k3 = new_id(r)
    step("6e 教师2 自建课程与班", c2 and k3, {"course": c2, "class": k3})

    _, r = call("POST", "/scj/activity", {
        "courseId": c2, "classId": k3, "title": "FEAT 引用卷 " + tag, "kind": "practice",
        "startAt": start, "endAt": end, "durationMin": 60,
        "problems": [{"problemId": fp_id, "score": 100, "sortNo": 1}]}, T2)
    a2 = new_id(r)
    _, r = call("POST", "/scj/activity/%s/publish" % a2, {}, T2)
    step("6f 跨教师引用已发布题可发布", a2 is not None and r.get("code") == 200, r)

    failed = [x for x in results if x[0] == "FAIL"]
    print("\n%d/%d passed" % (len(results) - len(failed), len(results)))
    if failed:
        print("FAILED: " + " | ".join(x[1] for x in failed))
        sys.exit(1)


if __name__ == "__main__":
    main()
