package com.georu.core.internal.scheduler;

import com.georu.core.internal.gate.ExecutionGate;
import com.georu.core.internal.gate.ExecutionUnit;
import com.georu.core.internal.gate.ExecutionUnitType;
import com.georu.core.internal.service.MigrationJobService;
import com.georu.core.internal.service.RunWindowGuard;
import com.georu.core.internal.service.TableMigrationService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 시간 윈도우 재시작 스케줄러: 시간 윈도우로 멈춘 테이블 이관 Job 을 허용 시간대에 <b>멈춘 곳부터 이어서</b> 돌린다.
 *
 * <ul>
 *   <li>찾기: 테이블마다(Job 이름 <code>&lt;플러그인&gt;-MigrationJob_&lt;테이블&gt;</code>) 가장 최근 인스턴스의 마지막 실행이
 *       시간 윈도우로 멈춘 것({@link RunWindowGuard#isTimeWindowStop}). 멈춘 뒤 같은 테이블을 새로 돌렸으면 그쪽이 최근이라 이어 가지 않는다.</li>
 *   <li>이어 가기: 원래 Job 파라미터 그대로 테이블 이관 경로({@link TableMigrationService})로 다시 낸다 - Spring Batch 가 같은 인스턴스를
 *       재시작해 끝난 단계는 건너뛰고 멈춘 단계는 Reader 가 남긴 위치부터 읽는다. JobOperator.restart 대신 이 경로를 쓰는 것은 전략의
 *       migrationId · 실행 게이트 등록 · 리스너를 직접 실행과 똑같이 타기 위해서다. 끝나면 이력(migration_jobs)도 직접 실행처럼 마무리한다.</li>
 *   <li>단일 실행 규칙: 게이트가 바쁘면 찾지도 않고, 비어 있으면 한 주기에 하나만 낸다. 실행기는 동기라 별도 스레드에서 돌린다.</li>
 *   <li>날짜 분할 · 시나리오 구간 Job(divideGroupId)은 건드리지 않는다 - 그룹이 허용 시간대까지 기다렸다가 이어 간다.</li>
 * </ul>
 *
 * 설정: georu.scheduler.enabled=true 로 켠다, georu.scheduler.cron 주기 (기본 10분). 요청 허용 시간대는 서버 georu.run-window 가 꺼져 있어도 지킨다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(prefix = "georu.scheduler", name = "enabled", havingValue = "true")
public class WindowedScheduler {

    /** 이보다 오래된 멈춤은 이어 가지 않는다 (하루 한 번 열리는 허용 시간대 + 여유) */
    static final Duration LOOKBACK = Duration.ofHours(48);
    /** 같은 멈춤을 이어 내다 이만큼 실패하면 그만둔다 (플러그인이 없어졌거나 파라미터가 맞지 않는 경우 등) */
    static final int MAX_FAILURES = 3;

    private final ExecutionGate executionGate;
    private final RunWindowGuard runWindowGuard;
    private final JobExplorer jobExplorer;
    private final TableMigrationService tableMigrationService;
    private final MigrationJobService migrationJobService;

    /**
     * 이어 돌리기 스레드 - 실행기가 동기라 Job 이 끝날 때까지 걸리므로 다른 @Scheduled 작업을 막지 않게 따로 둔다.
     * 데몬: 앱 종료 때 직접 실행(공용 풀)과 똑같이 MigrationShutdownHandler 가 실행 중 Job 을 멈추고 정리하며, 이 스레드가 JVM 종료를 붙잡지 않는다
     */
    private final ExecutorService resumeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "time-window-resume");
        t.setDaemon(true);
        return t;
    });
    /** 이어 돌리기를 낸(대기 · 실행 중) 인스턴스 - 게이트를 끈 환경에서 같은 멈춤을 두 번 내지 않게 */
    private final Set<Long> resuming = ConcurrentHashMap.newKeySet();
    /** 멈춘 실행별 이어 내기 실패 횟수 */
    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    @Scheduled(cron = "${georu.scheduler.cron:0 0/10 * * * *}")
    public void checkAndRestartJobs() {
        if (executionGate.isBusy()) {
            return;   // 다른 이관이 돌고 있으면 낼 수도 없으니 찾지도 않는다
        }
        try {
            long started = System.currentTimeMillis();
            List<JobExecution> stopped = findStoppedByTimeWindow();
            long tookMs = System.currentTimeMillis() - started;
            if (tookMs > 2000) {   // 테이블(Job 이름)마다 메타를 읽는다 - 운영 저장소가 느리면 주기를 늘린다
                log.warn("🐢 시간 윈도우 재개 확인이 오래 걸림: {}ms (멈춘 Job {}개). georu.scheduler.cron 주기를 늘리세요", tookMs, stopped.size());
            } else {
                log.debug("시간 윈도우 재개 확인 {}ms, 멈춘 Job {}개", tookMs, stopped.size());
            }
            stopped.stream()
                    .filter(e -> runWindowGuard.isAllowedNow(e.getJobParameters()))
                    .findFirst()
                    .ifPresent(this::resume);   // 게이트가 하나뿐이라 한 주기에 하나만
        } catch (Exception e) {
            log.error("❌ 시간 윈도우 재개 확인 중 오류", e);
        }
    }

    /** 시간 윈도우로 멈춘 테이블 이관 Job 의 마지막 실행들 (먼저 멈춘 것부터). 테이블마다 최근 인스턴스 하나만 보고, 구간 Job · 오래된 것은 뺀다 */
    List<JobExecution> findStoppedByTimeWindow() {
        LocalDateTime since = LocalDateTime.now().minus(LOOKBACK);
        List<JobExecution> out = new ArrayList<>();
        for (String name : jobExplorer.getJobNames()) {
            if (!name.contains("-MigrationJob_")) {
                continue;
            }
            for (JobInstance instance : jobExplorer.getJobInstances(name, 0, 1)) {
                JobExecution last = jobExplorer.getLastJobExecution(instance);
                if (RunWindowGuard.isTimeWindowStop(last) && endOf(last).isAfter(since)
                        && last.getJobParameters().getString("divideGroupId") == null
                        && !resuming.contains(instance.getInstanceId()) && failures.getOrDefault(last.getId(), 0) < MAX_FAILURES) {
                    out.add(last);
                }
            }
        }
        out.sort(Comparator.comparing(WindowedScheduler::endOf));
        return out;
    }

    private static LocalDateTime endOf(JobExecution e) {
        return e.getEndTime() != null ? e.getEndTime() : e.getCreateTime() != null ? e.getCreateTime() : LocalDateTime.MIN;
    }

    /** 게이트를 잡고 같은 파라미터로 다시 낸다. 게이트가 바쁘면 false (다음 주기에 다시) */
    boolean resume(JobExecution stopped) {
        JobParameters params = stopped.getJobParameters();
        String plugin = params.getString("pluginName"), table = params.getString("tableName"), migrationId = params.getString("migrationId");
        ExecutionUnit unit = executionGate.tryAcquire(ExecutionUnitType.SCHEDULE, "시간 윈도우 재개 " + plugin + "." + table, "SCHEDULER");
        if (unit == null) {
            log.info("⏭️ 시간 윈도우 재개 미룸 (다른 이관 실행 중): {}.{} jobExecutionId={}", plugin, table, stopped.getId());
            return false;
        }
        log.info("▶️ 시간 윈도우 허용 - 멈췄던 Job 을 이어서 실행: {}.{} (jobExecutionId={}, migrationId={})", plugin, table, stopped.getId(), migrationId);
        Long instanceId = stopped.getJobInstance().getInstanceId();
        resuming.add(instanceId);
        resumeExecutor.submit(() -> {
            try {
                JobExecution resumed = tableMigrationService.executeTableMigration(plugin, table, params);
                // 직접 실행처럼 이력 마무리 (상태 · 종료 시각 · 소요). 또 시간 윈도우로 멈췄으면 '완료' 로 덮지 않는다 (다음 허용 시간대에 다시 이어 감)
                if (migrationId != null && resumed != null && !RunWindowGuard.isTimeWindowStop(resumed)) {
                    migrationJobService.completeMigrationJob(migrationId, resumed);
                }
            } catch (Exception e) {
                int n = failures.merge(stopped.getId(), 1, Integer::sum);
                log.error("❌ 시간 윈도우 재개 실패 ({}/{}): {}.{} jobExecutionId={}", n, MAX_FAILURES, plugin, table, stopped.getId(), e);
                if (migrationId != null) {
                    migrationJobService.failMigrationJob(migrationId, "시간 윈도우 재개 실패 (" + n + "/" + MAX_FAILURES + "): " + e.getMessage(), null);
                }
            } finally {
                resuming.remove(instanceId);
                executionGate.close(unit);
            }
        });
        return true;
    }

    @PreDestroy
    void shutdown() {
        resumeExecutor.shutdown();   // 새 작업은 받지 않는다. 돌던 Job 은 MigrationShutdownHandler 가 멈추고 정리한다
    }
}
