# -*- coding: utf-8 -*-
"""语言三层限定 + 学生端分区 的端到端验收。

依据 spec: docs/superpowers/specs/2026-10-30-language-restriction-design.md §9.2
独立成文件而不是塞进 chain_e2e.py：本夹具要自建课程/班级/题目并改动课程语言，
混进主链会污染那 173 条断言的前置数据。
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
S = TOKENS["student"]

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
    print("%-4s %s%s" % ("PASS" if cond else "FAIL", name, "" if cond else "  :: " + json.dumps(detail, ensure_ascii=False, default=str)[:220]))


def new_id(resp):
    """POST 返回的 data 有时是对象、有时是裸 id，两种都要吃下。"""
    data = resp.get("data")
    if isinstance(data, dict):
        return data.get("id")
    return data


def find(rows, title):
    return next((x for x in rows or [] if x.get("title") == title), None)


def main():
    tag = str(int(time.time()))
    start = time.strftime("%Y-%m-%d %H:%M:%S")
    end = time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(time.time() + 7200))

    # ---- 1. 课程：语言要求原样入库、去空白去重 ----
    _, r = call("POST", "/scj/course", {"code": "LANG-" + tag, "name": "C 语言课程设计 " + tag,
                                        "languages": " c , java , c "}, T)
    course_id = new_id(r)
    step("1a 课程保存语言要求（去空白去重）", r.get("code") == 200 and course_id, r)
    _, r = call("GET", "/scj/course/" + str(course_id), token=T)
    step("1b 回读为 c,java", (r.get("data") or {}).get("languages") == "c,java", r.get("data"))

    _, r = call("POST", "/scj/course", {"code": "LANGX-" + tag, "name": "非法语言课程 " + tag,
                                        "languages": "c,csharp"}, T)
    step("1c 未知语言当场拒绝", r.get("code") != 200 and "csharp" in str(r.get("msg")), r)

    # 1a/1b 用的是 "c,java" 来验归一化；后面的用例判定要基于"课程只要 C"，先收紧
    _, r = call("GET", "/scj/course/" + str(course_id), token=T)
    db_c = r.get("data") or {}
    db_c["languages"] = "c"
    _, r = call("PUT", "/scj/course", db_c, T)
    step("1d 课程收紧为只要 c（后续判定的前提）", r.get("code") == 200, r)

    # ---- 2. 班级 + 学生入班 ----
    _, r = call("POST", "/scj/class", {"courseId": course_id, "name": "软件" + tag, "joinCode": "SCJ" + tag}, T)
    class_id = new_id(r)
    step("2a 建班级", r.get("code") == 200 and class_id, r)
    _, info = call("GET", "/system/user/getInfo", token=S)
    student_id = (info.get("data") or {}).get("user", {}).get("userId")
    _, r = call("POST", "/scj/class/%s/members" % class_id, {"userIds": [str(student_id)]}, T)
    step("2b 学生入班", r.get("code") == 200, r)

    def make_problem(title, languages):
        _, rr = call("POST", "/scj/problem", {
            "courseId": course_id, "title": title, "difficulty": 1,
            "statementMd": "输入两个整数，输出它们的和。", "inputSpec": "一行两个整数",
            "outputSpec": "一个整数", "sampleJson": "[]", "languages": languages,
            "timeLimitMs": 3000, "memoryLimitMb": 128,
            "cases": [{"inputData": "1 2\n", "expectedOutput": "3\n", "score": 100, "sortNo": 1, "sampleFlag": "Y"}]}, T)
        _, lst = call("GET", "/scj/problem/list?courseId=%s&pageSize=100" % course_id, token=T)
        prob = find(lst.get("rows"), title)
        if prob:
            call("POST", "/scj/problem/%s/publish" % prob["id"], {}, T)
        return prob

    p_dual = make_problem("LNGE 双语题 " + tag, "c,java")
    step("3a 题目支持 c,java 并 publishes", p_dual is not None, p_dual)
    p_java = make_problem("LNGE 仅Java题 " + tag, "java")
    step("3b 题目只支持 java", p_java is not None, p_java)
    p_obj = make_problem("LNGE 客观题 " + tag, "c")
    _, r = call("PUT", "/scj/problem", {"id": p_obj["id"], "courseId": course_id, "title": "LNGE 客观题 " + tag,
                                       "type": "single", "statementMd": "选 A", "difficulty": 1,
                                       "languages": "c", "optionsJson": '[{"key":"A","text":"甲"},{"key":"B","text":"乙"}]',
                                       "answerJson": '{"key":"A"}', "timeLimitMs": 1000, "memoryLimitMb": 128,
                                       "sampleJson": "[]", "cases": []}, T)
    call("POST", "/scj/problem/%s/publish" % p_obj["id"], {}, T)
    step("3c 客观题建成", r.get("code") == 200, r)

    # ---- 4. 发布：继承课程默认并固化 ----
    _, r = call("POST", "/scj/activity", {"courseId": course_id, "classId": class_id,
                                          "title": "语言限定卷 " + tag, "kind": "practice",
                                          "startAt": start, "endAt": end, "durationMin": 60,
                                          "problems": [{"problemId": p_dual["id"], "score": 100, "sortNo": 1},
                                                        {"problemId": p_obj["id"], "score": 10, "sortNo": 2}]}, T)
    act_id = new_id(r)
    _, r = call("POST", "/scj/activity/%s/publish" % act_id, {}, T)
    step("4a 继承课程 c 的卷子发布成功", r.get("code") == 200, r)
    _, r = call("GET", "/scj/activity/" + str(act_id), token=T)
    step("4b 发布时已固化进活动列（不再依赖课程）", (r.get("data") or {}).get("languages") == "c", r.get("data"))

    # ---- 5. 交集为空 → 发布被拒 ----
    _, r = call("POST", "/scj/activity", {"courseId": course_id, "classId": class_id,
                                          "title": "无解卷 " + tag, "kind": "practice",
                                          "startAt": start, "endAt": end, "durationMin": 60,
                                          "problems": [{"problemId": p_java["id"], "score": 100, "sortNo": 1}]}, T)
    bad_id = new_id(r)
    _, r = call("POST", "/scj/activity/%s/publish" % bad_id, {}, T)
    step("5 语言无交集时发布被拒且点名题目",
         r.get("code") != 200 and "无交集" in str(r.get("msg")) and "LNGE 仅Java题" in str(r.get("msg")), r)

    # ---- 6. 有效语言集接口 ----
    _, r = call("GET", "/scj/activity/%s/problems/%s/languages" % (act_id, p_dual["id"]), token=S)
    step("6 学生取到有效集恰为 [c]", r.get("code") == 200 and r.get("data") == ["c"], r)

    # ---- 7. 开考 + 提交按有效集判定 ----
    _, r = call("POST", "/scj/activity/%s/start" % act_id, {}, S)
    attempt = r.get("data") or {}
    step("7a 学生开考", r.get("code") == 200 and attempt.get("id"), r)
    _, r = call("POST", "/scj/submission", {"attemptId": attempt["id"], "problemId": p_dual["id"],
                                            "language": "java", "sourceCode": "print(1+2)"}, S)
    step("7b 用不在有效集的 java 提交被拒", r.get("code") != 200 and "要求 c" in str(r.get("msg")), r)
    _, r = call("POST", "/scj/submission", {"attemptId": attempt["id"], "problemId": p_dual["id"],
                                            "language": "c", "sourceCode": "int main(){}"}, S)
    step("7c 用 c 提交通过", r.get("code") == 200, r)

    # ---- 8. 已发布活动不可改语言 ----
    _, r = call("PUT", "/scj/activity", {"id": act_id, "courseId": course_id, "classId": class_id,
                                         "title": "语言限定卷 " + tag, "kind": "practice",
                                         "startAt": start, "endAt": end, "durationMin": 60,
                                         "languages": "java",
                                         "problems": [{"problemId": p_dual["id"], "score": 100, "sortNo": 1}]}, T)
    step("8 已发布且有作答时改语言被拒", r.get("code") != 200 and "已发布" in str(r.get("msg")), r)

    # ---- 9. 改课程不追溯已发布活动（L-7 的门）----
    _, r = call("GET", "/scj/course/" + str(course_id), token=T)
    db = r.get("data") or {}
    db["languages"] = "python"
    _, r = call("PUT", "/scj/course", db, T)
    step("9a 课程改为要求 python 成功", r.get("code") == 200, r)
    _, r = call("GET", "/scj/activity/%s/problems/%s/languages" % (act_id, p_dual["id"]), token=S)
    step("9b 已发布活动仍按 c 判（固化生效，未被追溯）", r.get("data") == ["c"], r)
    _, r = call("POST", "/scj/submission", {"attemptId": attempt["id"], "problemId": p_dual["id"],
                                            "language": "c", "sourceCode": "int main(){}"}, S)
    step("9c 学生仍可提交 c", r.get("code") == 200, r)
    _, r = call("POST", "/scj/submission", {"attemptId": attempt["id"], "problemId": p_dual["id"],
                                            "language": "python", "sourceCode": "print(1)"}, S)
    step("9d 提交 python 被拒（证明活动没跟着课程变）", r.get("code") != 200, r)

    # ---- 10. 客观题不受语言规则影响 ----
    _, r = call("POST", "/scj/answer", {"attemptId": attempt["id"], "problemId": p_obj["id"],
                                        "payload": '{"key":"A"}'}, S)
    step("10 客观题在要求 C 的题目集里照常作答", r.get("code") == 200, r)

    # ---- 11. 学生端分区 ----
    _, r = call("GET", "/scj/activity/my", token=S)
    rows = r.get("data") or []
    mine = find(rows, "语言限定卷 " + tag)
    ok = (mine or {}).get("phase") == "active" and (mine or {}).get("problemCount") == 2
    step("11a 列表返回 phase 与 problemCount 且本卷为 active", ok, mine)
    order = [x.get("phase") for x in rows]
    idx = {"active": 0, "upcoming": 1, "closed": 2}
    step("11b 列表按 active→upcoming→closed 排序",
         [idx[p] for p in order] == sorted(idx[p] for p in order), order[:12])
    step("11c VO 不再泄漏 ownerId/delFlag",
         all("ownerId" not in x and "delFlag" not in x for x in rows), rows[:1])

    with open(".local/language_e2e.log", "w", encoding="utf-8") as log:
        for state, name, detail in results:
            log.write(state + " " + name + " :: "
                      + json.dumps(detail, ensure_ascii=False, default=str)[:300] + chr(10))
    fails = [x for x in results if x[0] == "FAIL"]
    print("\nSUMMARY: %d/%d PASS, %d FAIL" % (len(results) - len(fails), len(results), len(fails)))
    return 1 if fails else 0


if __name__ == "__main__":
    raise SystemExit(main())
