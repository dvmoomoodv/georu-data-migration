package com.georu.core.internal.service;

import com.georu.core.internal.config.RunWindowProps;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("시간 윈도우 - 요청 허용 시간대(windowStartTime ~ windowEndTime)")
class RunWindowGuardRequestWindowTest {

    @Test
    @DisplayName("같은 날 구간: 시작 포함 · 끝 미포함")
    void sameDay() {
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(9, 0), "09:00", "18:00")).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(17, 59), "09:00", "18:00")).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(18, 0), "09:00", "18:00")).isFalse();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(8, 59), "09:00", "18:00")).isFalse();
    }

    @Test
    @DisplayName("자정을 넘는 구간: 21:00 ~ 07:00")
    void overMidnight() {
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(23, 0), "21:00", "07:00")).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(3, 0), "21:00", "07:00")).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(7, 0), "21:00", "07:00")).isFalse();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.of(12, 0), "21:00", "07:00")).isFalse();
    }

    @Test
    @DisplayName("비었거나 같거나 형식이 틀리면 요청 제한 없음 (형식은 요청 단계에서 막는다)")
    void noRestriction() {
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.NOON, null, null)).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.NOON, "21:00", null)).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.NOON, "09:00", "09:00")).isTrue();
        assertThat(RunWindowGuard.inRequestWindow(LocalTime.NOON, "9시", "18:00")).isTrue();
        assertThat(RunWindowGuard.validTime("21:00")).isTrue();
        assertThat(RunWindowGuard.validTime("24:00")).isFalse();
        assertThat(RunWindowGuard.validTime("9:00")).isFalse();
    }

    @Test
    @DisplayName("허용 시간대 두 칸: 둘 다 비우거나 둘 다 HH:mm (요청 검증 TableMigrationRequest.isTimeWindowValid)")
    void validWindow() {
        assertThat(RunWindowGuard.validWindow(null, " ")).isTrue();
        assertThat(RunWindowGuard.validWindow("21:00", "07:00")).isTrue();
        assertThat(RunWindowGuard.validWindow("21:00", null)).isFalse();
        assertThat(RunWindowGuard.validWindow("21:00", "7시")).isFalse();
        assertThat(RunWindowGuard.validWindow("21:00", "21:00")).isFalse();   // 같으면 뜻이 모호해 막는다
        com.georu.core.internal.request.TableMigrationRequest r = new com.georu.core.internal.request.TableMigrationRequest();
        r.setWindowStartTime("21:00");
        assertThat(r.isTimeWindowValid()).isTrue();   // 시간 윈도우를 안 켜면 보지 않는다
        r.setEnableTimeWindow(true);
        assertThat(r.isTimeWindowValid()).isFalse();
    }

    @Test
    @DisplayName("공용 구간 판정: 서버 금지 시간대는 끝 포함(inclusiveEnd), 요청 허용 시간대는 끝 미포함")
    void inRange() {
        LocalTime s = LocalTime.of(22, 0), e = LocalTime.of(6, 0);
        assertThat(RunWindowGuard.inRange(LocalTime.of(6, 0), s, e, true)).isTrue();
        assertThat(RunWindowGuard.inRange(LocalTime.of(6, 0), s, e, false)).isFalse();
        assertThat(RunWindowGuard.inRange(LocalTime.of(12, 0), s, e, true)).isFalse();
        assertThat(RunWindowGuard.inRange(LocalTime.of(9, 0), LocalTime.of(9, 0), LocalTime.of(18, 0), false)).isTrue();
    }

    @Test
    @DisplayName("enableTimeWindow 가 꺼져 있으면 허용 시간대가 있어도 제한 없음. 서버 설정이 꺼져 있어도 요청 시간대는 지킨다")
    void withJobParameters() {
        RunWindowGuard guard = new RunWindowGuard(new RunWindowProps());   // 서버 run-window 꺼짐 (기본)
        LocalTime now = LocalTime.now();
        String outStart = now.plusHours(2).withSecond(0).withNano(0).toString().substring(0, 5);
        String outEnd = now.plusHours(3).withSecond(0).withNano(0).toString().substring(0, 5);
        JobParameters off = new JobParametersBuilder().addString("enableTimeWindow", "false")
                .addString(RunWindowGuard.PARAM_WINDOW_START, outStart).addString(RunWindowGuard.PARAM_WINDOW_END, outEnd).toJobParameters();
        JobParameters on = new JobParametersBuilder().addString("enableTimeWindow", "true")
                .addString(RunWindowGuard.PARAM_WINDOW_START, outStart).addString(RunWindowGuard.PARAM_WINDOW_END, outEnd).toJobParameters();
        JobParameters onNoTimes = new JobParametersBuilder().addString("enableTimeWindow", "true").toJobParameters();

        assertThat(guard.isAllowedNow(off)).isTrue();
        assertThat(guard.isAllowedNow(on)).isFalse();         // 지금은 허용 시간대(2~3시간 뒤) 밖
        assertThat(guard.isAllowedNow(onNoTimes)).isTrue();   // 시간대 없음 + 서버 설정 꺼짐
    }
}
