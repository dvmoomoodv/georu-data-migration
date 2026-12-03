package com.georu.core.internal.listener;

import com.georu.core.internal.service.RunWindowGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.JobParameters;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;

/**
 * 시간 윈도우 Job 리스너 (enableTimeWindow 가 켜진 Job).
 *
 * <ul>
 *   <li>beforeJob: 지금이 허용 시간대가 아니면 실패로 끝내지 않고 '멈춤(시간 윈도우 대기)' 으로 둔다 - STOPPING 이면 Spring Batch 가
 *       첫 단계 전에 STOPPED 로 끝낸다. 재시작 스케줄러(WindowedScheduler)나 날짜 분할 그룹이 허용 시간대에 같은 파라미터로 이어서 돌린다.</li>
 *   <li>afterJob: 시간 윈도우로 멈춘 실행(시작 전 대기 · 도중 중지)에 전용 종료 코드 {@link RunWindowGuard#EXIT_CODE} 를 붙인다.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WindowedJobListener implements JobExecutionListener {

    private final RunWindowGuard runWindowGuard;

    @Override
    public void beforeJob(@NonNull JobExecution jobExecution) {
        JobParameters jobParameters = jobExecution.getJobParameters();
        String jobName = jobExecution.getJobInstance().getJobName();
        String tableName = jobParameters.getString("tableName", "unknown");

        if (!runWindowGuard.isAllowedNow(jobParameters)) {
            String statusInfo = runWindowGuard.getStatusInfo(jobParameters);
            log.warn("⏸️ 허용 시간대 밖이라 시작하지 않고 멈춤(시간 윈도우 대기). Job: {}, Table: {}, Status: {}", jobName, tableName, statusInfo);
            jobExecution.getExecutionContext().putString(RunWindowGuard.STOP_REASON_KEY,
                    RunWindowGuard.STOP_REASON + " - outside allowed time at start (" + statusInfo + ")");
            jobExecution.setStatus(BatchStatus.STOPPING);
            return;
        }
        // 허용 시간대 안에서 시작: 지난 실행의 멈춤 사유가 실행 컨텍스트에 이어져 왔으면 지운다 (이번 실행을 사람이 멈춰도 자동 재개되지 않게)
        jobExecution.getExecutionContext().remove(RunWindowGuard.STOP_REASON_KEY);
        log.info("🚀 Starting migration job: {} for table: {} (timeWindow: {})", jobName, tableName, RunWindowGuard.enabled(jobParameters));
    }

    @Override
    public void afterJob(@NonNull JobExecution jobExecution) {
        // 시간 윈도우로 멈춘 실행 표시: 전용 종료 코드 + 사유 (시작 전 멈춤은 실행 컨텍스트가 저장되지 않으므로 재시작 스케줄러는 종료 코드로 찾는다)
        if (jobExecution.getStatus() == BatchStatus.STOPPED && jobExecution.getExecutionContext().containsKey(RunWindowGuard.STOP_REASON_KEY)) {
            String reason = jobExecution.getExecutionContext().getString(RunWindowGuard.STOP_REASON_KEY);
            jobExecution.setExitStatus(jobExecution.getExecutionContext().containsKey(RunWindowGuard.CTX_RESUME_UNSUPPORTED)
                    ? new ExitStatus(ExitStatus.STOPPED.getExitCode(), reason + " - 이 Reader 는 읽은 위치를 남기지 못해 자동으로 이어 가지 않습니다 (다시 실행 필요)")
                    : new ExitStatus(RunWindowGuard.EXIT_CODE, reason));
        }
        JobParameters jobParameters = jobExecution.getJobParameters();
        String jobName = jobExecution.getJobInstance().getJobName();
        String tableName = jobParameters.getString("tableName", "unknown");

        if (RunWindowGuard.isTimeWindowStop(jobExecution)) {
            log.warn("⏸️ 시간 윈도우로 멈춤 - 허용 시간대에 이어서 실행: {} (table: {}, {})", jobName, tableName, jobExecution.getExitStatus().getExitDescription());
        } else if (jobExecution.getStatus().isUnsuccessful()) {
            log.error("❌ Migration job failed: {} for table: {} (status: {}, exitCode: {})",
                    jobName, tableName, jobExecution.getStatus(), jobExecution.getExitStatus().getExitCode());
        } else {
            log.info("✅ Migration job completed successfully: {} for table: {} (status: {})", jobName, tableName, jobExecution.getStatus());
        }
        if (jobExecution.getStartTime() != null && jobExecution.getEndTime() != null) {
            log.info("⏱️ Job execution time: {} ms for table: {}", Duration.between(jobExecution.getStartTime(), jobExecution.getEndTime()).toMillis(), tableName);
        }
    }
}
