# -*- coding: utf-8 -*-
"""变异注入小工具：精确串替换 + 备份还原，专治 sed 转义与 Maven 增量编译跳过。

用法：
    python .local/mutate.py apply <file> <find> <replace>   # 备份到 .local/mutate.bak 后替换
    python .local/mutate.py revert <file>                    # 还原并 touch（强制重编）

替换必须命中恰好一次：命中 0 次说明变异写错了（门根本没被碰），
命中 2 次以上说明改到了不该改的地方，两种情况都直接失败退出。
"""
import os
import shutil
import sys
import time

BAK = os.path.join(os.path.dirname(os.path.abspath(__file__)), "mutate.bak")


def fail(msg):
    print("MUTATE_FAIL: " + msg)
    sys.exit(2)


def apply_(path, find, replace):
    with open(path, encoding="utf-8") as f:
        src = f.read()
    hits = src.count(find)
    if hits != 1:
        fail("命中 %d 次（要求恰好 1 次）：%r" % (hits, find))
    shutil.copy2(path, BAK)
    with open(path, "w", encoding="utf-8") as f:
        f.write(src.replace(find, replace))
    print("MUTATE_APPLIED -> %s" % replace)


def revert(path):
    if not os.path.exists(BAK):
        fail("没有备份：%s" % BAK)
    shutil.copyfile(BAK, path)
    now = time.time()
    os.utime(path, (now, now))
    print("MUTATE_REVERTED_and_touched")


if __name__ == "__main__":
    if len(sys.argv) < 3:
        fail("参数不足")
    mode, path = sys.argv[1], sys.argv[2]
    if mode == "apply":
        if len(sys.argv) != 5:
            fail("apply 需要 file/find/replace")
        apply_(path, sys.argv[3], sys.argv[4])
    elif mode == "revert":
        revert(path)
    else:
        fail("未知模式 " + mode)
