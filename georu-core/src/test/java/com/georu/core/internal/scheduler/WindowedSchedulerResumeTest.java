package com.georu.core.internal.scheduler;

import com.georu.core.internal.config.RunWindowProps;
import com.georu.core.internal.service.MigrationJobService;
import com.georu.core.internal.gate.ExecutionGate;
import com.georu.core.internal.gate.ExecutionUnit;
import com.georu.core.internal.gate.ExecutionUnitType;
import com.georu.core.internal.service.RunWindowGuard;
import com.georu.core.internal.service.TableMigrationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("시간 윈도우 재시작 스케줄러 - 멈춘 Job 찾기 · 같은 파라미터로 이어 돌리기")
class WindowedSchedulerResumeTest {

    private static final String JOB = "demo.member-MigrationJob_tb_member_login_log";

    private final JobExplorer explorer = mock(JobExplorer.class);
    private final ExecutionGate gate = mock(ExecutionGate.class);
    private final TableMigrationService tables = mock(TableMigrationService.class);
    private final MigrationJobService jobs = mock(MigrationJobService.class);
    private final WindowedScheduler scheduler = new WindowedScheduler(gate, new RunWindowGuard(new RunWindowProps()), explorer, tables, jobs);

    private static JobExecution exec(long id, BatchStatus status, String reasonKeyValue, String exitCode, JobParameters params, LocalDateTime end) {
        JobExecution e = new JobExecution(new JobInstance(id, JOB), id, params);
        e.setStatus(status);
        e.setEndTime(end);
        if (reasonKeyValue != null) {
            e.getExecutionContext().putString(RunWindowGuard.STOP_REASON_KEY, reasonKeyValue);
        }
        if (exitCode != null) {
            e.setExitStatus(new ExitStatus(exitCode, "reason"));
        }
        return e;
    }

    private static JobParameters params(String extraKey, String extraValue) {
        JobParametersBuilder b = new JobParametersBuilder().addString("pluginName", "demo.member").addString("tableName", "tb_member_login_log")
                .addString("migrationId", "m-1").addString("enableTimeWindow", "true");
        if (extraKey != null) {
            b.addString(extraKey, extraValue);
        }
        return b.toJobParameters();
    }

    @Test
    @DisplayName("시간 윈도우로 멈춘 마지막 실행만 고른다 (전용 종료 코드 · 실행 컨텍스트 사유). 구간 Job · 다른 이유의 중지 · 완료 · 오래된 것은 뺀다")
    void findsOnlyTimeWindowStops() {
        LocalDateTime now = LocalDateTime.now();
        JobExecution midRun = exec(1, BatchStatus.STOPPED, RunWindowGuard.STOP_REASON + " - outside allowed time", RunWindowGuard.EXIT_CODE, params(null, null), now.minusHours(2));
        JobExecution atStart = exec(2, BatchStatus.STOPPED, null, RunWindowGuard.EXIT_CODE, params(null, null), now.minusHours(1));
        JobExecution divideUnit = exec(3, BatchStatus.STOPPED, null, RunWindowGuard.EXIT_CODE, params("divideGroupId", "DIV-1"), now);
        JobExecution userStop = exec(4, BatchStatus.STOPPED, RunWindowGuard.STOP_REASON + " - 지난 실행 사유가 이어져 옴", "STOPPED", params(null, null), now);   // 사유가 남아 있어도 종료 코드가 아니면 아님
        JobExecution done = exec(5, BatchStatus.COMPLETED, null, RunWindowGuard.EXIT_CODE, params(null, null), now);
        JobExecution old = exec(6, BatchStatus.STOPPED, null, RunWindowGuard.EXIT_CODE, params(null, null), now.minusDays(5));
        List<JobExecution> all = List.of(midRun, atStart, divideUnit, userStop, done, old);
        when(explorer.getJobNames()).thenReturn(List.of(JOB, "someOtherJob"));
        when(explorer.getJobInstances(eq(JOB), eq(0), anyInt())).thenReturn(all.stream().map(JobExecution::getJobInstance).toList());
        all.forEach(e -> when(explorer.getLastJobExecution(e.getJobInstance())).thenReturn(e));

        assertThat(scheduler.findStoppedByTimeWindow()).containsExactly(midRun, atStart);   // 먼저 멈춘 것부터
    }

    @Test
    @DisplayName("게이트가 바쁘면 다음 주기로 미루고, 비어 있으면 원래 파라미터 그대로 다시 내고 이력을 마무리한다 (Spring Batch 가 멈춘 곳부터 이어 감)")
    void resumesWithSameParameters() throws Exception {
        JobParameters p = params(null, null);
        JobExecution stopped = exec(1, BatchStatus.STOPPED, null, RunWindowGuard.EXIT_CODE, p, LocalDateTime.now());

        when(gate.tryAcquire(eq(ExecutionUnitType.SCHEDULE), anyString(), anyString())).thenReturn(null);
        assertThat(scheduler.resume(stopped)).isFalse();
        verify(tables, never()).executeTableMigration(anyString(), anyString(), any(JobParameters.class));

        ExecutionUnit unit = mock(ExecutionUnit.class);
        JobExecution resumed = exec(2, BatchStatus.COMPLETED, null, null, p, LocalDateTime.now());
        when(gate.tryAcquire(eq(ExecutionUnitType.SCHEDULE), anyString(), anyString())).thenReturn(unit);
        when(tables.executeTableMigration("demo.member", "tb_member_login_log", p)).thenReturn(resumed);
        assertThat(scheduler.resume(stopped)).isTrue();
        verify(tables, timeout(3000)).executeTableMigration("demo.member", "tb_member_login_log", p);
        verify(jobs, timeout(3000)).completeMigrationJob("m-1", resumed);
        verify(gate, timeout(3000)).close(unit);
        scheduler.shutdown();
    }
}
