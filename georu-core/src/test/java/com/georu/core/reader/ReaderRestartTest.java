package com.georu.core.reader;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ChunkListener;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 시간 윈도우로 멈춘 Job 을 같은 파라미터로 다시 내면 멈춘 다음 행부터 읽는다 - 실제 Spring Batch Job 재시작 + H2 메타.
 * (시간 윈도우 청크 리스너처럼 청크 시작 때 setTerminateOnly 로 멈춘다)
 */
@DisplayName("Reader 재시작 - 멈춘 Job 을 같은 파라미터로 다시 내면 이어서 읽는다")
class ReaderRestartTest {

    private JobRepository repo;
    private DataSourceTransactionManager tm;

    @BeforeEach
    void setUp() throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setUrl("jdbc:h2:mem:rr_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE");
        new ResourceDatabasePopulator(new ClassPathResource("org/springframework/batch/core/schema-h2.sql")).execute(ds);
        tm = new DataSourceTransactionManager(ds);
        JobRepositoryFactoryBean rf = new JobRepositoryFactoryBean();
        rf.setDataSource(ds);
        rf.setTransactionManager(tm);
        rf.afterPropertiesSet();
        repo = rf.getObject();
    }

    private JobExecution launch(List<String> written, ChunkListener listener, JobParameters params) throws Exception {
        var step = new StepBuilder("s", repo).<String, String>chunk(10, tm)
                .reader(new AbstractPagingItemReaderTestModeTest.InMemoryReader())   // 25건, pageSize 10
                .writer(chunk -> written.addAll(chunk.getItems()))
                .listener(listener)
                .build();
        Job job = new JobBuilder("j", repo).start(step).build();
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(repo);
        launcher.afterPropertiesSet();
        return launcher.run(job, params);
    }

    @Test
    void 멈춘_뒤_같은_파라미터로_다시_내면_멈춘_다음_행부터_읽고_중복이_없다() throws Exception {
        JobParameters params = new JobParametersBuilder().addString("tableName", "t").addString("migrationId", "m-1").toJobParameters();
        List<String> written = new ArrayList<>();

        // 1차: 첫 청크(1~10)가 끝난 뒤 시작하는 청크에서 멈춤 표시 → 그 청크(11~20)까지 하고 STOPPED
        AtomicBoolean stopped = new AtomicBoolean();
        JobExecution first = launch(written, new ChunkListener() {
            @Override
            public void beforeChunk(ChunkContext context) {
                if (written.size() >= 10 && stopped.compareAndSet(false, true)) {
                    context.getStepContext().getStepExecution().setTerminateOnly();
                }
            }
        }, params);
        assertThat(first.getStatus()).isEqualTo(BatchStatus.STOPPED);
        assertThat(written).hasSize(20);

        // 2차: 같은 파라미터로 다시 냄 → 같은 인스턴스 재시작, 21번째 행부터
        List<String> resumed = new ArrayList<>();
        JobExecution second = launch(resumed, new ChunkListener() { }, params);
        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(second.getJobInstance().getInstanceId()).isEqualTo(first.getJobInstance().getInstanceId());
        assertThat(resumed).containsExactly("row-21", "row-22", "row-23", "row-24", "row-25");

        List<String> all = new ArrayList<>(written);
        all.addAll(resumed);
        assertThat(all).containsExactlyElementsOf(IntStream.rangeClosed(1, 25).mapToObj(i -> "row-" + i).toList());   // 빠짐 · 중복 없음
    }
}
