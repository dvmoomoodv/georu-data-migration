package com.georu.core.internal.product.verdict;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("구간 Job 결과 알림의 날짜 분할 줄")
class DivideInfoTest {

    private static JobParameters unit(String group, String unit, String start, String end) {
        return new JobParametersBuilder()
                .addString("divideGroupId", group).addLong("divideSequence", 3L).addLong("divideTotalCount", 13L)
                .addString("divideUnit", unit).addString("startDate", start).addString("endDate", end)
                .toJobParameters();
    }

    @Test
    @DisplayName("테이블 이관 분할 · 시나리오 분할 단계는 구간 번호 · 날짜 · 단위 · 그룹을 적는다")
    void divided() {
        assertThat(MigrationVerdictListener.divideInfo(unit("DIV-1", "1개월", "20251201", "20251231")))
                .isEqualTo("날짜 분할 3/13구간 · 2025-12-01 ~ 2025-12-31 · 1개월 단위 · 그룹 DIV-1");
        assertThat(MigrationVerdictListener.divideInfo(unit("SCF-1", "1개월", "20251201", "20251231")))
                .startsWith("시나리오 날짜 분할 3/13구간");
    }

    @Test
    @DisplayName("분할 없는 Job · 분할 없는 시나리오 단계(단위 \"-\")는 null")
    void notDivided() {
        assertThat(MigrationVerdictListener.divideInfo(new JobParameters())).isNull();
        assertThat(MigrationVerdictListener.divideInfo(new JobParametersBuilder()
                .addString("divideGroupId", "SCF-1").addLong("divideSequence", 1L).addLong("divideTotalCount", 1L)
                .addString("divideUnit", "-").toJobParameters())).isNull();
    }
}
