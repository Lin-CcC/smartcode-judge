"""离线回归。只运行文件内的固定程序，不读队列、不连接后端。"""

import sys
import unittest
from unittest.mock import patch

import worker


class SelftestBoundaryTest(unittest.TestCase):
    # 题意为整数分数达到 60 即及格，输出 1，未及格输出 0。
    reference = "print(int(int(input()) >= 60))"
    mutant = "print(int(int(input()) > 60))"
    original = [
        {"id": 1, "input": "59\n", "expected": "0"},
        {"id": 2, "input": "61\n", "expected": "1"},
    ]
    boundary = {"id": 3, "input": "60\n", "expected": "1"}

    def judge(self, source, cases):
        with patch.object(worker, "PYTHON_BIN", sys.executable):
            result = worker.execute({
                "kind": "selftest",
                "selftestRunId": "42",
                "language": "python",
                "sourceCode": source,
                "timeLimitMs": 5000,
                "cases": cases,
            })
        self.assertEqual(result["kind"], "selftest")
        self.assertEqual(result["selftestRunId"], "42")
        self.assertEqual([row["caseId"] for row in result["cases"]], [c["id"] for c in cases])
        return result

    def test_mutant_survives_original_cases(self):
        result = self.judge(self.mutant, self.original)
        self.assertEqual(result["verdict"], "AC", result)
        self.assertEqual([row["verdict"] for row in result["cases"]], ["AC", "AC"])

    def test_boundary_distinguishes_mutant_from_reference(self):
        cases = self.original + [self.boundary]
        correct = self.judge(self.reference, cases)
        self.assertEqual(correct["verdict"], "AC", correct)
        wrong = self.judge(self.mutant, cases)
        self.assertEqual(wrong["verdict"], "WA", wrong)
        self.assertEqual([row["verdict"] for row in wrong["cases"]], ["AC", "AC", "WA"])
        self.assertEqual(correct["cases"][-1]["output"].strip(), "1")
        self.assertEqual(wrong["cases"][-1]["output"].strip(), "0")


if __name__ == "__main__":
    unittest.main()
