import json
import sys

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
plan = json.load(open(".local/rename_restore_plan.json", encoding="utf-8"))


def esc(s):
    return s.replace("\\", "\\\\").replace("'", "\\'")


fwd = [
    "-- 撤销 2026-10-30 12:32:45 误批量改名：title/update_time 还原为 binlog 行前镜像",
    "USE `ry-vue`;",
]
rev = [
    "-- 反向：重新贴回 LNGE legacy <id> 标签",
    "USE `ry-vue`;",
]
for p in plan:
    pid = p["id"]
    fwd.append(
        "UPDATE `scj_problem` SET title='{}', update_time='{}' "
        "WHERE id={} AND title='LNGE legacy {}';".format(esc(p["title"]), p["update_time"], pid, pid)
    )
    rev.append(
        "UPDATE `scj_problem` SET title='LNGE legacy {}' WHERE id={};".format(pid, pid)
    )
fwd.append("SELECT COUNT(*) AS still_legacy FROM `scj_problem` WHERE title LIKE 'LNGE legacy %';")
rev.append("SELECT COUNT(*) AS legacy_now FROM `scj_problem` WHERE title LIKE 'LNGE legacy %';")

open(".local/restore_problem_titles.sql", "w", encoding="utf-8").write("\n".join(fwd) + "\n")
open(".local/reapply_legacy_labels.sql", "w", encoding="utf-8").write("\n".join(rev) + "\n")
print("fwd stmts", len(plan), "rev stmts", len(plan))
