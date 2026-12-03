package com.georu.core.internal.divide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("날짜 분할 알림 문구")
class DivideTextTest {

    @Test
    @DisplayName("기간 · 분할 기준 · 한 줄 요약")
    void summary() {
        assertThat(DivideText.period("20251001", "20261031")).isEqualTo("2025-10-01 ~ 2026-10-31");
        assertThat(DivideText.day(null)).isEqualTo("-");
        assertThat(DivideText.basis("1개월", 13)).isEqualTo("1개월 단위 · 13구간");
        assertThat(DivideText.basis("-", 1)).isEqualTo("1구간");
        assertThat(DivideText.summary("20251001", "20261031", "1개월", 13)).isEqualTo("2025-10-01 ~ 2026-10-31 · 1개월 단위 · 13구간");
        assertThat(DivideText.range(null)).isEqualTo("(분할 없음)");
    }

    @Test
    @DisplayName("구간 목록은 상한을 넘으면 가운데를 줄인다")
    void rangeLines() {
        List<DateRange> ranges = new ArrayList<>();
        LocalDate d = LocalDate.of(2025, 1, 1);
        for (int i = 1; i <= 30; i++, d = d.plusDays(1)) {
            ranges.add(DateRange.of(i, d, d));
        }
        List<String> lines = DivideText.rangeLines(ranges);
        assertThat(lines).hasSize(DivideText.RANGE_LINES_MAX);
        assertThat(lines.get(0)).isEqualTo("1) 2025-01-01 ~ 2025-01-01");
        assertThat(lines.get(12)).isEqualTo("… 7구간 생략");   // 앞 12 · 뒤 11
        assertThat(lines.get(lines.size() - 1)).isEqualTo("30) 2025-01-30 ~ 2025-01-30");
        assertThat(DivideText.rangeLines(ranges.subList(0, 3))).containsExactly(
                "1) 2025-01-01 ~ 2025-01-01", "2) 2025-01-02 ~ 2025-01-02", "3) 2025-01-03 ~ 2025-01-03");
    }

    @Test
    @DisplayName("실패 · 미실행 구간만 사유와 함께 적는다")
    void problemLines() {
        DateRange r1 = DateRange.of(1, LocalDate.of(2025, 10, 1), LocalDate.of(2025, 10, 31));
        DateRange r2 = DateRange.of(2, LocalDate.of(2025, 11, 1), LocalDate.of(2025, 11, 30));
        DateRange r3 = DateRange.of(3, LocalDate.of(2025, 12, 1), LocalDate.of(2025, 12, 31));
        List<DateDivideTaskResult> results = List.of(
                DateDivideTaskResult.builder().sequence(1).dateRange(r1).status(BatchStatus.COMPLETED).build(),
                DateDivideTaskResult.builder().sequence(2).dateRange(r2).status(BatchStatus.FAILED).errorMessage("ORA-01013\n  timeout").build(),
                DateDivideTaskResult.notRun(3, r3, "앞 구간 실패로 멈춤"));
        assertThat(DivideText.problemLines(results)).containsExactly(
                "2) 2025-11-01 ~ 2025-11-30 실패 - ORA-01013 timeout",
                "3) 2025-12-01 ~ 2025-12-31 미실행 - 앞 구간 실패로 멈춤");
    }
}
