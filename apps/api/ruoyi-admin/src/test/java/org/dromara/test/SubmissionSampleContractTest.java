package org.dromara.test;

import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.submission.controller.SubmissionController;
import org.dromara.scj.submission.service.SampleRunService;
import org.dromara.scj.submission.service.SubmissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("样例自测接口契约：runId 必须在 data 里，不能被当成 msg")
public class SubmissionSampleContractTest {

    private static final String RUN_ID = "0123456789abcdef0123456789abcdef";

    private final SampleRunService sampleRunService = mock(SampleRunService.class);
    private final SubmissionController controller = new SubmissionController(
        mock(SubmissionService.class), sampleRunService, mock(ActivityService.class));

    @BeforeEach
    void setUp() {
        when(sampleRunService.start(anyLong(), anyLong(), anyString(), anyString())).thenReturn(RUN_ID);
    }

    @Test
    @DisplayName("R.ok(runId) 会命中 ok(String msg) 重载，必须返回结构化 runId")
    void runIdLivesInData() {
        R<Map<String, String>> result = controller.sample(Map.of(
            "attemptId", 10L, "problemId", 20L, "language", "python", "sourceCode", "print(1)"));

        assertEquals(200, result.getCode());
        assertEquals(RUN_ID, result.getData().get("runId"));
        assertEquals("操作成功", result.getMsg());
    }

    @Test
    @DisplayName("缺失源码按空串处理，由服务层报“代码不能为空”而不是把 null 当代码")
    void missingSourcePassedAsEmpty() {
        controller.sample(Map.of("attemptId", 10L, "problemId", 20L, "language", "python"));

        verify(sampleRunService).start(10L, 20L, "python", "");
    }

    @Test
    @DisplayName("缺失作答/题目参数给出明确错误")
    void missingIdRejected() {
        assertThrows(ServiceException.class,
            () -> controller.sample(Map.of("problemId", 20L, "language", "python", "sourceCode", "print(1)")));
    }
}
