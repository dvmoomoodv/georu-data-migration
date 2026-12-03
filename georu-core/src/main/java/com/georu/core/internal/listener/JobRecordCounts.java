package com.georu.core.internal.listener;

import com.georu.core.config.TestModeContext;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * migration_jobs 건수 계산.Step 리스너·Job 리스너·전략이 같은 식을 쓴다.
 *
 * <ul>
 *   <li>source = 읽은 건수</li>
 *   <li>target = success = Writer 에 넘긴 건수 − 적재 실패(Queue Writer flush 실패) − 테스트 모드로 적재하지 않은 건수.
 *       Step 의 writeCount 는 큐에 넘긴 기준이라 실패를 모른다</li>
 *   <li>failure = 적재 실패 + 변환 오류</li>
 *   <li>skip = Spring Batch skip(읽기·변환·적재) + 테스트 모드로 적재하지 않은 건수 + 타겟에 이미 있어 건너뛴 건수(빠진 행 채우기)</li>
 * </ul>
 */
public record JobRecordCounts(int source, int target, int success, int failure, int skip) {

    public static JobRecordCounts of(StepExecution step) {
        long writeFailed = TestModeContext.getLong(step, TestModeContext.CTX_WRITE_FAILED);
        long writeSkippedByMode = TestModeContext.getLong(step, TestModeContext.CTX_WRITE_SKIPPED);
        long processErrors = TestModeContext.getLong(step, TestModeContext.CTX_PROCESS_ERRORS);
        long alreadyPresent = TestModeContext.getLong(step, TestModeContext.CTX_WRITE_ALREADY_PRESENT);
        int written = (int) Math.max(0, step.getWriteCount() - writeFailed - writeSkippedByMode - alreadyPresent);
        return new JobRecordCounts((int) step.getReadCount(), written, written,
                (int) (writeFailed + processErrors), (int) (step.getSkipCount() + writeSkippedByMode + alreadyPresent));
    }

    /** Job 의 모든 Step 합계 */
    public static JobRecordCounts of(JobExecution job) {
        int source = 0, target = 0, success = 0, failure = 0, skip = 0;
        for (StepExecution step : job.getStepExecutions()) {
            JobRecordCounts c = of(step);
            source += c.source;
            target += c.target;
            success += c.success;
            failure += c.failure;
            skip += c.skip;
        }
        return new JobRecordCounts(source, target, success, failure, skip);
    }

    /**
     * 같은 인스턴스의 실행들의 Step (시간 윈도우로 멈췄다 같은 파라미터로 이어 간 Job). all: 모든 실행의 Step - 읽기 · 쓰기 · skip 처럼
     * 실행마다 새로 세는 건수를 더할 때. latest: Step 이름마다 가장 최근 실행 - 실행 컨텍스트 카운터는 재시작 때 이어지는 누적값이라 이것만 쓴다
     */
    public record InstanceSteps(List<StepExecution> all, List<StepExecution> latest) {
    }

    /** explorer 가 없거나 이전 실행이 없으면 이번 실행만 (이력 건수 · 완료 판정 공용) */
    public static InstanceSteps instanceSteps(JobExecution job, JobExplorer explorer) {
        List<StepExecution> all = new ArrayList<>(job.getStepExecutions());
        Map<String, StepExecution> latest = new LinkedHashMap<>();
        job.getStepExecutions().forEach(s -> latest.put(s.getStepName(), s));
        if (explorer != null && job.getJobInstance() != null) {
            for (JobExecution other : explorer.getJobExecutions(job.getJobInstance())) {
                if (Objects.equals(other.getId(), job.getId())) {
                    continue;
                }
                for (StepExecution s : other.getStepExecutions()) {
                    all.add(s);
                    latest.merge(s.getStepName(), s, (a, b) -> a.getId() == null || (b.getId() != null && a.getId() >= b.getId()) ? a : b);
                }
            }
        }
        return new InstanceSteps(all, new ArrayList<>(latest.values()));
    }

    /** 인스턴스 합계: Step 실행 건수는 모든 실행을 더하고, 실행 컨텍스트 카운터는 Step 마다 가장 최근 실행 것 */
    public static JobRecordCounts of(InstanceSteps steps) {
        long read = 0, write = 0, skip = 0, writeFailed = 0, writeSkippedByMode = 0, processErrors = 0, alreadyPresent = 0;
        for (StepExecution s : steps.all()) {
            read += s.getReadCount();
            write += s.getWriteCount();
            skip += s.getSkipCount();
        }
        for (StepExecution s : steps.latest()) {
            writeFailed += TestModeContext.getLong(s, TestModeContext.CTX_WRITE_FAILED);
            writeSkippedByMode += TestModeContext.getLong(s, TestModeContext.CTX_WRITE_SKIPPED);
            processErrors += TestModeContext.getLong(s, TestModeContext.CTX_PROCESS_ERRORS);
            alreadyPresent += TestModeContext.getLong(s, TestModeContext.CTX_WRITE_ALREADY_PRESENT);
        }
        int written = (int) Math.max(0, write - writeFailed - writeSkippedByMode - alreadyPresent);
        return new JobRecordCounts((int) read, written, written, (int) (writeFailed + processErrors), (int) (skip + writeSkippedByMode + alreadyPresent));
    }
}
