# -*- coding: utf-8 -*-
"""按映射表为 scj 控制器插入 @ScjPortal 注解。

幂等：已标注的方法/类跳过。插入位置在该方法第一个映射注解之前，或类声明之前。
"""
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

ROOT = Path("apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj")

# 控制器 -> (类级端集合, {方法名: 端集合})
SPEC = {
    "course/controller/CourseController.java": ("TEACHER", {"my": "TEACHER, STUDENT"}),
    "course/controller/ClassController.java": ("TEACHER", {"join": "TEACHER, STUDENT"}),
    "problem/controller/ProblemController.java": ("TEACHER, STUDENT", {"cases": "TEACHER"}),
    "activity/controller/ActivityController.java": ("TEACHER", {
        "my": "STUDENT", "start": "STUDENT", "myAttempt": "STUDENT", "submit": "STUDENT",
        "attempt": "TEACHER, STUDENT", "problems": "TEACHER, STUDENT", "get": "TEACHER, STUDENT"}),
    "answer/controller/AnswerController.java": ("STUDENT", {"review": "TEACHER"}),
    "submission/controller/SubmissionController.java": ("STUDENT", {
        "byActivity": "TEACHER", "rejudge": "TEACHER", "detail": "TEACHER, STUDENT"}),
    "grade/controller/GradeController.java": ("TEACHER", {"my": "STUDENT"}),
    "stats/controller/StatsController.java": ("TEACHER", {}),
    "llm/controller/LlmReviewController.java": ("TEACHER", {}),
    "exam/controller/ExamController.java": ("TEACHER", {
        "checkIn": "TEACHER, STUDENT", "my": "TEACHER, STUDENT"}),
    "proctor/controller/ProctorController.java": ("TEACHER", {
        "heartbeat": "STUDENT", "report": "STUDENT", "my": "STUDENT"}),
}

IMPORT = "import org.dromara.scj.portal.ScjPortal;"
MAPPING_ANNOS = ("@GetMapping", "@PostMapping", "@PutMapping", "@DeleteMapping",
                 "@PatchMapping", "@RequestMapping")


def annotation(portals):
    return "    @ScjPortal({%s})" % ", ".join("Portal." + p.strip() for p in portals.split(","))


def ensure_import(text):
    if IMPORT in text:
        return text
    lines = text.splitlines(keepends=True)
    last_import = max(i for i, l in enumerate(lines) if l.startswith("import "))
    enum_line = next((i for i, l in enumerate(lines) if l.startswith("import org.dromara.scj.portal.Portal;")), None)
    if enum_line is None:
        lines.insert(last_import + 1, "import org.dromara.scj.portal.Portal;\n")
        last_import = max(i for i, l in enumerate(lines) if l.startswith("import "))
    if "import org.dromara.scj.portal.Portal;" not in text:
        pass
    lines.insert(last_import + 1, IMPORT + "\n")
    return "".join(lines)


def insert_method(text, method, portals):
    """在目标方法的第一个映射注解之前插入 @ScjPortal。"""
    sig = re.compile(r"^    (?:public|protected) [\w<>,\[\]. ?]+ %s\(" % re.escape(method))
    lines = text.splitlines(keepends=True)
    idx = next((i for i, l in enumerate(lines) if sig.match(l)), None)
    if idx is None:
        return text, "找不到方法 " + method
    # 向上回溯到注解块起始处
    start = idx
    while start - 1 >= 0:
        prev = lines[start - 1].strip()
        if prev.startswith("@") or prev.startswith(MAPPING_ANNOS):
            start -= 1
            continue
        if prev == "":
            break
        break
    if any("ScjPortal" in lines[j] for j in range(start, idx)):
        return text, "已标注 " + method
    lines.insert(start, annotation(portals) + "\n")
    return "".join(lines), "插入 " + method


def insert_class(text, cls_name, portals):
    pat = re.compile(r"^public class %s" % re.escape(cls_name), re.M)
    m = pat.search(text)
    if not m:
        return text, "找不到类声明"
    line_no = text[:m.start()].count("\n")
    lines = text.splitlines(keepends=True)
    start = line_no
    while start - 1 >= 0 and lines[start - 1].strip().startswith("@"):
        start -= 1
    if any("ScjPortal" in lines[j] for j in range(start, line_no + 1)):
        return text, "类已标注"
    lines.insert(start, "    @ScjPortal({%s})\n" % ", ".join("Portal." + p.strip() for p in portals.split(",")))
    return "".join(lines), "类级 " + portals


def main():
    report = []
    for rel, (cls_portals, methods) in SPEC.items():
        path = ROOT / rel
        if not path.exists():
            report.append("!! 缺文件 " + rel)
            continue
        text = path.read_text(encoding="utf-8")
        cls_name = path.stem
        text, msg = insert_class(text, cls_name, cls_portals)
        acts = [msg]
        for m_name, portals in methods.items():
            text, msg = insert_method(text, m_name, portals)
            acts.append(msg)
        text = ensure_import(text)
        path.write_text(text, encoding="utf-8")
        report.append("%-34s %s" % (cls_name, "; ".join(acts)))
    print("\n".join(report))


if __name__ == "__main__":
    main()
