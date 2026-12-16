# -*- coding: utf-8 -*-
"""题目详情可见性：学生只能读自己活动里的已发布题（2026-10-31 修复）。

复现面：/scj/problem/{id} 原先对任何登录用户放行 status=published，
学生可枚举 id 提前读到考题题面与样例。修复后口径：
- 出题人 / 任课教师 / 超管：不看活动，照旧；
- 教师（非任课）：已发布题可读（共享题库），标答仍由 forViewer 抹空；
- 学生：必须是非草稿活动引用了该题且自己在活动任一班级在册。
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


def denied(resp):
    return resp.get("code") != 200 and "无权" in (resp.get("msg") or "")


def main():
    tag = str(int(time.time()))
    start = time.strftime("%Y-%m-%d %H:%M:%S")
    end = time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(time.time() + 7200))

    _, r = call("POST", "/scj/course", {"code": "VIS-" + tag, "name": "可见性验收 " + tag,
                                        "languages": "python"}, T)
    course_id = new_id(r)
    step("0a 建课程", r.get("code") == 200 and course_id, r)

    _, r = call("POST", "/scj/class", {"courseId": course_id, "name": "可见性班 " + tag,
                                       "joinCode": "VZ" + tag}, T)
    class_id = new_id(r)
    _, info = call("GET", "/system/user/getInfo", token=S)
    student_id = (info.get("data") or {}).get("user", {}).get("userId")
    _, r = call("POST", "/scj/class/%s/members" % class_id, {"userIds": [str(student_id)]}, T)
    step("0b 建班并收学生1", class_id and r.get("code") == 200, r)

    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "VIS 已发布题 " + tag, "type": "single",
        "difficulty": 1, "statementMd": "题面内容", "sampleJson": "[]", "languages": "python",
        "optionsJson": '[{"key":"A","text":"甲"},{"key":"B","text":"乙"}]',
        "answerJson": '{"key":"A"}', "timeLimitMs": 1000, "memoryLimitMb": 128,
        "cases": [{"inputData": "1\n", "expectedOutput": "1\n", "score": 100,
                   "sortNo": 1, "sampleFlag": "Y"}]}, T)
    pub_id = new_id(r)
    call("POST", "/scj/problem/%s/publish" % pub_id, {}, T)
    step("0c 建并发布题目（尚未放进任何活动）", pub_id is not None, r)

    _, r = call("POST", "/scj/problem", {
        "courseId": course_id, "title": "VIS 草稿题 " + tag, "type": "single",
        "difficulty": 1, "statementMd": "草稿题面", "sampleJson": "[]", "languages": "python",
        "optionsJson": '[{"key":"A","text":"甲"}]',
        "answerJson": '{"key":"A"}', "timeLimitMs": 1000, "memoryLimitMb": 128,
        "cases": []}, T)
    draft_id = new_id(r)
    step("0d 建草稿题", draft_id is not None, r)

    # 1. 学生按 id 读未分配题目：必须被拒
    _, r = call("GET", "/scj/problem/" + str(pub_id), token=S)
    step("1a 学生1 读未分配已发布题被拒", denied(r), r)
    _, r = call("GET", "/scj/problem/" + str(pub_id), token=OUT)
    step("1b 非本班学生读同题被拒", denied(r), r)
    _, r = call("GET", "/scj/problem/" + str(pub_id) + "/samples", token=S)
    step("1c 学生1 读该题样例同被拒", denied(r), r)

    # 2. 教师口径不变
    _, r = call("GET", "/scj/problem/" + str(pub_id), token=T)
    own = r.get("data") or {}
    step("2a 出题人读到标答", r.get("code") == 200 and own.get("answerJson"), r)
    _, r = call("GET", "/scj/problem/" + str(pub_id), token=T2)
    foreign = r.get("data") or {}
    step("2b 教师2 共享题可读但标答抹空",
         r.get("code") == 200 and foreign.get("title") and foreign.get("answerJson") is None, foreign)
    _, r = call("GET", "/scj/problem/" + str(draft_id), token=T2)
    step("2c 教师2 读草稿题仍被拒", denied(r), r)

    # 3. 放进活动后学生可见
    _, r = call("POST", "/scj/activity", {
        "courseId": course_id, "classIds": [class_id],
        "title": "VIS 卷 " + tag, "kind": "practice",
        "startAt": start, "endAt": end, "durationMin": 60,
        "problems": [{"problemId": pub_id, "score": 100, "sortNo": 1}]}, T)
    activity_id = new_id(r)
    call("POST", "/scj/activity/%s/publish" % activity_id, {}, T)
    step("3a 建卷并发布", activity_id is not None, r)

    _, r = call("GET", "/scj/problem/" + str(pub_id), token=S)
    seen = r.get("data") or {}
    step("3b 活动发布后学生1 可读", r.get("code") == 200 and seen.get("title"), r)
    _, r = call("GET", "/scj/problem/" + str(pub_id), token=OUT)
    step("3c 非本班学生仍不可读", denied(r), r)
    _, r = call("GET", "/scj/problem/" + str(pub_id) + "/samples", token=S)
    step("3d 学生1 可读该题样例", r.get("code") == 200 and isinstance(r.get("data"), list), r)

    passed = sum(1 for s, _, _ in results if s == "PASS")
    print("\nSUMMARY: %d/%d PASS, %d FAIL" % (passed, len(results), len(results) - passed))
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
