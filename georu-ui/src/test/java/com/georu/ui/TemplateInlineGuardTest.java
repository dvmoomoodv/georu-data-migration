package com.georu.ui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Thymeleaf 는 화면 스크립트 안의 대괄호 + 여는 괄호를 인라인 식의 시작으로 읽는다. 뒤쪽 어딘가의 닫는 짝과 묶이면
 * 템플릿 오류가 나고 응답이 중간에 끊겨 화면이 끝까지 그려지지 않는다 (0.0.2 이력 화면). 서버 값을 넣는
 * 주석 형태(슬래시 · 별표로 시작하는 인라인 식)만 허용한다.
 */
@DisplayName("템플릿 - 스크립트에 뜻하지 않은 Thymeleaf 인라인 식이 없다")
class TemplateInlineGuardTest {

    private static final Path TEMPLATES = Path.of("src/main/resources/templates");

    @Test
    @DisplayName("대괄호 + 여는 괄호, 대괄호 두 개는 주석형 인라인 식에서만 쓴다")
    void noAccidentalInline() throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(TEMPLATES)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".html")).toList()) {
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String open : new String[] {"[(", "[["}) {
                        String line = lines.get(i);
                        for (int at = line.indexOf(open); at >= 0; at = line.indexOf(open, at + 1)) {
                            boolean comment = at >= 2 && line.startsWith("/*", at - 2);
                            if (!comment) {
                                found.add(TEMPLATES.relativize(f) + ":" + (i + 1) + " " + open);
                            }
                        }
                    }
                }
            }
        }
        assertThat(found).as("고칠 곳 (인덱스를 변수로 빼거나 대괄호 사이에 공백)").isEmpty();
    }
}
