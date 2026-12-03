package com.georu.core.internal.listener;

import com.georu.core.config.TestModeContext;
import com.georu.core.internal.config.RunWindowProps;
import com.georu.core.internal.service.RunWindowGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("시간 윈도우 재개 - 멈춤 표시 · 이어 간 Job 의 건수 합산")
class TimeWindowResumeMarkTest {

    private static final JobParameters PARAMS = new JobParametersBuilder().addString("tableName", "t").addString("enableTimeWindow", "true").toJobParameters();

    private static JobExecution job(long id, BatchStatus status) {
        JobExecution e = new JobExecution(new JobInstance(1L, "demo-MigrationJob_t"), id, PARAMS);
        e.setStatus(status);
        return e;
    }

    @Test
    @DisplayName("이번 실행이 시간 윈도우로 멈췄으면 전용 종료 코드, 위치를 남기지 못하는 Reader 면 일반 STOPPED (자동 재개 안 함)")
    void exitCodeMark() {
        WindowedJobListener listener = new WindowedJobListener(new RunWindowGuard(new RunWindowProps()));

        JobExecution resumable = job(1, BatchStatus.STOPPED);
        resumable.getExecutionContext().putString(RunWindowGuard.STOP_REASON_KEY, RunWindowGuard.STOP_REASON + " - outside allowed time");
        listener.afterJob(resumable);
        assertThat(RunWindowGuard.isTimeWindowStop(resumable)).isTrue();

        JobExecution excel = job(2, BatchStatus.STOPPED);
        excel.getExecutionContext().putString(RunWindowGuard.STOP_REASON_KEY, RunWindowGuard.STOP_REASON);
        excel.getExecutionContext().putString(RunWindowGuard.CTX_RESUME_UNSUPPORTED, "true");
        listener.afterJob(excel);
        assertThat(RunWindowGuard.isTimeWindowStop(excel)).isFalse();
        assertThat(excel.getExitStatus().getExitDescription()).contains("다시 실행");

        // 허용 시간대 안에서 시작한 실행은 지난 멈춤 사유를 지운다 → 사람이 멈춰도 시간 윈도우 멈춤이 아니다
        JobExecution manual = job(3, BatchStatus.STARTING);
        manual.getExecutionContext().putString(RunWindowGuard.STOP_REASON_KEY, RunWindowGuard.STOP_REASON);
        listener.beforeJob(manual);
        manual.setStatus(BatchStatus.STOPPED);
        listener.afterJob(manual);
        assertThat(RunWindowGuard.isTimeWindowStop(manual)).isFalse();
    }

    @Test
    @DisplayName("이어 간 Job 건수: Step 실행 건수는 실행마다 더하고, 실행 컨텍스트 카운터(이어지는 누적값)는 가장 최근 실행 것만")
    void instanceCounts() {
        JobExecution first = job(1, BatchStatus.STOPPED);
        StepExecution s1 = first.createStepExecution("step");
        s1.setId(10L);
        s1.setReadCount(500);
        s1.setWriteCount(500);
        s1.getExecutionContext().putLong(TestModeContext.CTX_WRITE_FAILED, 5L);

        JobExecution second = job(2, BatchStatus.COMPLETED);
        StepExecution s2 = second.createStepExecution("step");
        s2.setId(11L);
        s2.setReadCount(300);
        s2.setWriteCount(300);
        s2.getExecutionContext().putLong(TestModeContext.CTX_WRITE_FAILED, 7L);   // 재시작 때 5 가 이어져 와 2 를 더한 누적값

        JobExplorer explorer = mock(JobExplorer.class);
        when(explorer.getJobExecutions(second.getJobInstance())).thenReturn(List.of(second, first));

        JobRecordCounts counts = JobRecordCounts.of(JobRecordCounts.instanceSteps(second, explorer));
        assertThat(counts.source()).isEqualTo(800);
        assertThat(counts.failure()).isEqualTo(7);          // 5 + 7 = 12 로 두 번 세지 않는다
        assertThat(counts.target()).isEqualTo(800 - 7);
    }
}
