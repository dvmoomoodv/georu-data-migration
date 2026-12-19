#!/bin/bash
# ============================================================================
# georu Local Execution Script (Linux/Mac)
# ============================================================================
# Usage: ./run-scripts/run-local.sh
#        ./run-scripts/run-local.sh dev
#        ./run-scripts/run-local.sh local 8g
#        ./run-scripts/run-local.sh local 16g DEBUG
# ============================================================================
# ----------------------------------------------------------------------------
# 사양 · 단계별 설정 (앱 서버 1대, 소스·타겟 DB 제외)
#   저장소 루트 README.md '시스템 요구 사항' 과 같은 값이다. 바꿀 때는 README 와 모든 실행 스크립트 주석을 같이 고친다
#
#   항목                 설정 키                                              최소       권장         최적
#   용도                 -                                                    데모·개발  리허설·중간  대용량 본 이관
#   CPU / RAM            -                                                    2코어/4GB  4코어/8GB    8코어+/24GB+
#   디스크 여유          -                                                    5GB        20GB SSD     50GB+ SSD
#   JVM 힙 (Xms=Xmx)     실행 스크립트 HEAP 인자                              2g         4g~6g        16g (기본값)
#   컨테이너 메모리      APP_MEM_LIMIT (힙 = 한도 x 70%)                      3g (기본)  6g~8g        23g
#   Writer 스레드 W      georu.batch.queue.writer-thread-count                2          4 (기본)     6
#   큐 용량              georu.batch.queue.capacity                           100000     500000 (기본) 1000000
#   flush 건수           georu.batch.queue.flush-size                         2000       5000 (기본)  5000
#   배치 INSERT 단위     georu.batch.queue.batch-insert-size                  500        500 (기본)   1000
#   청크 크기            실행 요청 chunkSize                                  200        200 (기본)   500~1000
#   fetch 크기           georu.datasource.<소스>.mybatis.configuration.default-fetch-size  1000  1000 (기본)  1000
#   소스 풀 (J*2+2)      georu.datasource.<소스>.hikari.maximum-pool-size     4          6            8
#   타겟 풀 (J*W+2)      georu.datasource.<타겟>.hikari.maximum-pool-size     4          8            12~20
#   운영 저장소 풀       georu.datasource.operation.hikari.maximum-pool-size  5 (기본)   5 (기본)     8
#   엑셀 셀 상한         georu.excel.xlsx-max-cells                           500000     1000000      3000000
#
#   - J = 동시 이관 수 = 1 (실행 게이트). W 를 바꾸면 타겟 풀도 같이 바꾼다. 타겟 DB max_connections >= 풀 합계
#   - 힙은 RAM 의 2/3 이하. 필요 힙 ~= 1GB + (capacity + W x flush-size x 2) x 행 크기(보통 1~2KB, 넓은 행 5KB+)
#   - 큐 Writer 를 끄면(georu.batch.queue.enabled=false) W · 큐 설정은 쓰지 않아 한 단계 낮춰도 된다.
#       단 키 거르기(빠진 행 채우기) · 적재 재시도 · 미적재 감지가 빠지므로 본 이관에서는 켜 둔다
#   - 스케줄러(georu.scheduler.enabled)는 최대 사양을 바꾸지 않는다 (실행은 늘 하나). 오래 켜 두므로 디스크 ·
#       운영 저장소를 넉넉히 두고, 허용 시간대 안에 끝낼 처리량으로 단계를 고른다
#   - OOM 이면 logs/heapdump.hprof 가 힙 크기만큼 생긴다. 디스크는 힙 x 2 이상 비워 둔다
#   - 설정 키는 프로파일 yml(application-<프로파일>.yml)에 적는다. 한 번만 바꿔 볼 때는 환경변수
#       SPRING_APPLICATION_JSON='{"georu":{"batch":{"queue":{"writer-thread-count":6}}}}'
#   - 이 스크립트의 HEAP 기본값 16g 는 '최적' 단계다. RAM 이 24GB 보다 적으면 줄여서 띄운다
#       최소 ./run-scripts/run-local.sh local 2g   권장 ./run-scripts/run-local.sh local 4g
# ----------------------------------------------------------------------------

PROFILE=${1:-local}
HEAP_SIZE=${2:-16g}
LOG_LEVEL=${3:-INFO}

echo "============================================"
echo "georu Application Launcher"
echo "============================================"

# Change to project root
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
cd "$PROJECT_ROOT"

# Find JAR file
JAR_FILE=$(ls -t build/libs/*.jar 2>/dev/null | grep -v '\-plain.jar' | head -1)

if [ -z "$JAR_FILE" ] || [ ! -f "$JAR_FILE" ]; then
    echo "[ERROR] JAR file not found."
    echo "[TIP] Run build first (repo root): ./gradlew :examples:demo:bootJar"
    exit 1
fi

echo "[JAR] $JAR_FILE"
echo "[Profile] $PROFILE"
echo "[Heap] $HEAP_SIZE"
echo "[LogLevel] $LOG_LEVEL"

# Create logs directory
mkdir -p logs

# JVM options
JVM_OPTS=(
    # Memory settings
    "-Xms${HEAP_SIZE}"
    "-Xmx${HEAP_SIZE}"

    # ZGC settings
    "-XX:+UnlockExperimentalVMOptions"
    "-XX:+UseZGC"

    # Encoding
    "-Dfile.encoding=UTF-8"

    # OOM handling
    "-XX:+HeapDumpOnOutOfMemoryError"
    "-XX:HeapDumpPath=logs/heapdump.hprof"
    "-XX:+ExitOnOutOfMemoryError"

    # GC logs
    "-Xlog:gc*:file=logs/gc.log:time,uptime,level,tags:filecount=5,filesize=10m"
    "-Xlog:gc+phases=debug:file=logs/gc-phases.log:time,uptime:filecount=3,filesize=5m"

    # Spring profile
    "-Dspring.profiles.active=${PROFILE}"

    # Log level
    "-Dlogging.level.root=${LOG_LEVEL}"
)

echo ""
echo "Starting application..."
echo "============================================"

exec java "${JVM_OPTS[@]}" -jar "$JAR_FILE"

