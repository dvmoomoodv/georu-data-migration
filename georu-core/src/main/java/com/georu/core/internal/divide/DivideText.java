package com.georu.core.internal.divide;

import java.util.ArrayList;
import java.util.List;

/**
 * 날짜 분할을 알림 · 로그에 적는 문구. 테이블 이관 분할 · 시나리오 분할 단계 · 구간 Job 결과가 같은 표기를 쓴다.
 * 날짜는 소스 SQL 규약(yyyyMMdd)으로 들어와 {@code yyyy-MM-dd} 로 보인다.
 */
public final class DivideText {

    /** 구간 목록을 다 적지 않고 앞뒤만 남기는 기준 (월 단위 2년까지는 다 적는다) */
    public static final int RANGE_LINES_MAX = 24;

    private DivideText() {
    }

    /** yyyyMMdd → yyyy-MM-dd (그 밖의 형식은 그대로, 비었으면 "-") */
    public static String day(String ymd) {
        if (ymd == null || ymd.isBlank()) {
            return "-";
        }
        String s = ymd.trim();
        return s.matches("\\d{8}") ? s.substring(0, 4) + "-" + s.substring(4, 6) + "-" + s.substring(6) : s;
    }

    /** 기간: "2025-10-01 ~ 2026-10-31" */
    public static String period(String startYmd, String endYmd) {
        return day(startYmd) + " ~ " + day(endYmd);
    }

    /** 구간 1개. 분할 없는 단위(null)는 "(분할 없음)" */
    public static String range(DateRange r) {
        return r == null ? "(분할 없음)" : period(r.getStartYmd(), r.getEndYmd());
    }

    /** 분할 기준: "1개월 단위 · 13구간" */
    public static String basis(String unitLabel, int rangeCount) {
        return (unitLabel == null || unitLabel.isBlank() || "-".equals(unitLabel) ? "" : unitLabel + " 단위 · ") + rangeCount + "구간";
    }

    /** 한 줄 요약: "2025-10-01 ~ 2026-10-31 · 1개월 단위 · 13구간" */
    public static String summary(String startYmd, String endYmd, String unitLabel, int rangeCount) {
        return period(startYmd, endYmd) + " · " + basis(unitLabel, rangeCount);
    }

    /**
     * 구간 목록 "1) 2025-10-01 ~ 2025-10-31". {@link #RANGE_LINES_MAX} 를 넘으면 앞 · 뒤 몇 줄만 남기고 가운데를 줄인다
     */
    public static List<String> rangeLines(List<DateRange> ranges) {
        List<String> out = new ArrayList<>();
        if (ranges == null) {
            return out;
        }
        int n = ranges.size(), head = RANGE_LINES_MAX / 2, tail = RANGE_LINES_MAX - head - 1;
        for (int i = 0; i < n; i++) {
            if (n > RANGE_LINES_MAX && i == head) {
                out.add("… " + (n - head - tail) + "구간 생략");
                i = n - tail - 1;
                continue;
            }
            out.add((i + 1) + ") " + range(ranges.get(i)));
        }
        return out;
    }

    /** 실패 · 미실행 구간 줄: "3) 2025-12-01 ~ 2025-12-31 실패 - 사유" (성공 구간은 뺀다) */
    public static List<String> problemLines(List<DateDivideTaskResult> results) {
        List<String> out = new ArrayList<>();
        if (results == null) {
            return out;
        }
        for (DateDivideTaskResult r : results) {
            if (r.isSuccess()) {
                continue;
            }
            String why = r.getErrorMessage() == null || r.getErrorMessage().isBlank() ? "" : " - " + oneLine(r.getErrorMessage(), 120);
            out.add(r.getSequence() + ") " + range(r.getDateRange()) + (r.isNotRun() ? " 미실행" : " 실패") + why);
        }
        return out;
    }

    private static String oneLine(String s, int max) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
