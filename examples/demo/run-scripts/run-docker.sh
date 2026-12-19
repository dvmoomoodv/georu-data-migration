#!/bin/bash
# ============================================================================
# georu Docker 실행 스크립트 (로컬 데모: Oracle DEMO → MySQL demo_tobe, 운영저장소 H2)
#
#   ./run-scripts/run-docker.sh db             # oracle + mysql 기동 (healthy 까지 대기)
#   ./run-scripts/run-docker.sh build          # 앱 이미지 빌드
#   ./run-scripts/run-docker.sh up             # db + app 기동
#   ./run-scripts/run-docker.sh demo           # 데모 초기화: demo_tobe 비우기 → app 다시 기동 (docker-compose.demo.yml)
#   ./run-scripts/run-docker.sh xdb            # 여러 DB 예제 demo.xdb: PostgreSQL · SQL Server · MariaDB 기동 → 데모 초기화 → app (DEMO_XDB_ENABLED=true)
#   ./run-scripts/run-docker.sh notice         # 이미 있는 DB 볼륨에 데모 공지(demo.notice, 이관 상태 예제) 테이블 넣기 (Oracle NTC_* · MySQL tb_notice 등)
#   ./run-scripts/run-docker.sh logs [svc]     # 로그 따라가기 (기본 app)
#   ./run-scripts/run-docker.sh ps             # 상태
#   ./run-scripts/run-docker.sh down           # 컨테이너 중지 (볼륨 유지)
#   ./run-scripts/run-docker.sh reset          # 컨테이너 + DB 볼륨 삭제 (init 스크립트 재실행용, 확인 입력)
#   ./run-scripts/run-docker.sh sql-oracle     # sqlplus migrator@FREEPDB1
#   ./run-scripts/run-docker.sh sql-mysql      # mysql demo_tobe
#   ./run-scripts/run-docker.sh health         # 앱 health / 테이블 건수 요약
#   ./run-scripts/run-docker.sh admin-password # 운영 UI 로그인: 초기 설정(/setup)을 무작위 비밀번호로 끝내고 docker/volumes/.admin-password 에 보관
#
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
#   - 이 스크립트는 컨테이너로 띄우므로 힙은 docker/.env 의 APP_MEM_LIMIT 로 정한다 (위 '컨테이너 메모리' 줄)
#   - 앱과 DB 를 이 PC 에서 함께 띄울 때 더 필요한 양 (Docker Desktop 할당 메모리 > 컨테이너 한도 합계):
#       최소  기본 데모 (db · up)  한도 합계 약 7GB (앱 3 + Oracle 3 + MySQL 1)          -> RAM 8GB,  디스크 15GB
#       권장  여러 DB 예제 (xdb)   약 10GB (+ PostgreSQL 0.5 · SQL Server 2 · MariaDB 0.5) -> RAM 16GB, 디스크 20GB
#       최적  큰 데이터로 시험      APP_MEM_LIMIT 6g~23g + DB 한도 상향                    -> RAM 32GB+, SSD 50GB+
#   - Apple Silicon: xdb 의 mssql-init 만 amd64 에뮬레이션이라 느리다. Windows: WSL2 또는 Git Bash 에서 실행
# ----------------------------------------------------------------------------
# ============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
cd "$PROJECT_ROOT"

ENV_FILE="docker/.env"
if [ ! -f "$ENV_FILE" ]; then
  cp docker/.env.example "$ENV_FILE"
  echo "[INFO] $ENV_FILE 생성 (docker/.env.example 복사). 필요 시 편집 후 다시 실행하세요."
fi
# shellcheck disable=SC1090
set -a; . "$ENV_FILE"; set +a

DC=(docker compose --env-file "$ENV_FILE")
CMD="${1:-help}"; shift || true

case "$CMD" in
  db)
    chmod +x docker/oracle/init/*.sh
    "${DC[@]}" up -d oracle mysql
    echo "[INFO] Oracle 최초 기동은 수 분 소요. 진행: docker logs -f georu-oracle | grep DB-INIT"
    "${DC[@]}" up -d --wait oracle mysql
    "${DC[@]}" ps
    ;;
  build)
    "${DC[@]}" build app "$@"
    ;;
  up)
    chmod +x docker/oracle/init/*.sh
    "${DC[@]}" up -d --wait oracle mysql
    "${DC[@]}" up -d app
    "${DC[@]}" ps
    echo "[INFO] Swagger: http://localhost:${APP_PORT:-8083}/swagger-ui/index.html"
    ;;
  demo)
    # 리셋은 demo-reset 컨테이너가 한다 (앱은 데이터를 지우지 않음). 채번 선점 상태가 앱 메모리에 있어 app 도 다시 만든다
    DCD=("${DC[@]}" -f docker-compose.yml -f docker-compose.demo.yml)
    if docker ps --format '{{.Names}}' | grep -qx georu; then
      read -r -p "앱(georu)이 실행 중입니다. demo_tobe 를 비우고 앱을 다시 띄웁니다. 계속? [y/N] " ans
      [ "${ans:-N}" = "y" ] || { echo "취소"; exit 0; }
    fi
    chmod +x docker/oracle/init/*.sh
    "${DCD[@]}" up -d --wait oracle mysql
    "${DCD[@]}" up -d --force-recreate demo-reset app
    "${DCD[@]}" logs demo-reset
    "${DCD[@]}" ps
    echo "[INFO] 데모 안내: http://localhost:${APP_PORT:-8083}/ui  "
    ;;
  xdb)
    # 소스 3대(Oracle · PostgreSQL · SQL Server) · 타겟 2대(MySQL · MariaDB). 끄려면 ./run-scripts/run-docker.sh demo (DEMO_XDB_ENABLED=false)
    export DEMO_XDB_ENABLED=true
    DCX=("${DC[@]}" --profile xdb -f docker-compose.yml -f docker-compose.demo.yml)
    chmod +x docker/oracle/init/*.sh
    "${DCX[@]}" up -d --wait oracle mysql postgres mssql mariadb
    "${DCX[@]}" up mssql-init
    "${DCX[@]}" up -d --force-recreate demo-reset app
    "${DCX[@]}" logs demo-reset
    "${DCX[@]}" ps
    echo "[INFO] 시나리오 demo-xdb: http://localhost:${APP_PORT:-8083}/ui (안내서 데모 8절)"
    ;;
  notice)
    # 새 볼륨은 init 스크립트가 넣는다. 예전에 만든 볼륨에만 필요 (다시 실행하면 이미 있다는 오류만 나고 데이터는 그대로)
    docker exec -e NLS_LANG=KOREAN_KOREA.AL32UTF8 georu-oracle bash -c "echo exit | sqlplus -s DEMO/demo@//localhost:1521/${ORACLE_PDB:-FREEPDB1} @/opt/init-sql/46_demo_notice.sql" | grep -E 'ORA-|SP2-' | sort | uniq -c | head -5 || true
    docker exec -i georu-mysql mysql -uroot -p"${MYSQL_ROOT_PASSWORD:-password}" < docker/mysql/init/23_demo_notice_schema.sql
    docker exec georu-oracle bash -c "echo \"SET PAGESIZE 0 FEEDBACK OFF
SELECT table_name FROM all_tables WHERE owner = 'DEMO' AND table_name LIKE 'NTC%' ORDER BY 1;\" | sqlplus -s ${ORACLE_APP_USER:-migrator}/${ORACLE_APP_PASSWORD:-migrator}@//localhost:1521/${ORACLE_PDB:-FREEPDB1}"
    echo "[INFO] 데모 공지 테이블 준비 끝. 앱을 다시 빌드 · 기동하면 플러그인 demo.notice 가 보입니다"
    ;;
  logs)
    "${DC[@]}" logs -f "${1:-app}"
    ;;
  ps)
    "${DC[@]}" ps
    ;;
  down)
    "${DC[@]}" down
    ;;
  reset)
    read -r -p "컨테이너와 DB 볼륨(oracle_data, mysql_data)을 삭제합니다. 계속? [y/N] " ans
    [ "${ans:-N}" = "y" ] || { echo "취소"; exit 0; }
    "${DC[@]}" down -v
    echo "[INFO] H2 운영저장소(docker/volumes/data)는 유지됩니다. 함께 지우려면: rm -rf docker/volumes/data"
    ;;
  sql-oracle)
    docker exec -it georu-oracle sqlplus "${ORACLE_APP_USER:-migrator}/${ORACLE_APP_PASSWORD:-migrator}@//localhost:1521/${ORACLE_PDB:-FREEPDB1}"
    ;;
  sql-mysql)
    docker exec -it georu-mysql mysql -uroot -p"${MYSQL_ROOT_PASSWORD:-password}" "${MYSQL_DATABASE:-demo_tobe}"
    ;;
  admin-password)
    # 운영 UI 로그인(기본 켜짐). 고정 비밀번호 없이: 관리자 계정이 없으면 초기 설정 화면(/setup)을 무작위 비밀번호로 끝내고 docker/volumes/.admin-password (git 제외)
    # 이미 정한 뒤면(파일 있음) 그 값을 보여 준다. 다시 만들려면 파일을 지우고 GEORU_ADMIN_RESET_PASSWORD=true 로 app 을 재기동한 뒤 다시 실행
    PW_FILE="docker/volumes/.admin-password"
    if [ -s "$PW_FILE" ]; then
      echo "[INFO] 관리자 비밀번호 파일이 이미 있습니다: $PW_FILE (admin / $(cat "$PW_FILE"))"; exit 0
    fi
    BASE="http://localhost:${APP_PORT:-8083}"
    JAR=$(mktemp)
    SETUP=$(curl -s -c "$JAR" -o /dev/null -w '%{http_code}' "$BASE/setup")
    if [ "$SETUP" != "200" ]; then echo "[ERROR] 초기 설정 화면이 열리지 않습니다 (HTTP $SETUP). 이미 계정이 있으면 GEORU_ADMIN_RESET_PASSWORD=true 로 app 을 재기동하세요"; rm -f "$JAR"; exit 1; fi
    XSRF=$(grep XSRF-TOKEN "$JAR" | awk '{print $NF}')
    NEW=$(head -c 32 /dev/urandom | od -An -tx1 | tr -d '[:space:]' | head -c 20)   # pipefail 아래에서 SIGPIPE 가 나지 않는 조합
    CODE=$(curl -s -b "$JAR" -o /dev/null -w '%{http_code}:%{redirect_url}' -X POST "$BASE/setup" --data-urlencode "password=$NEW" --data-urlencode "password2=$NEW" --data-urlencode "_csrf=$XSRF")
    rm -f "$JAR"
    case "$CODE" in 302:*login?setup) ;; *) echo "[ERROR] 초기 설정 실패 ($CODE)"; exit 1;; esac
    mkdir -p docker/volumes && umask 077 && printf '%s' "$NEW" > "$PW_FILE"
    echo "[INFO] 관리자 비밀번호를 정했습니다. admin / $NEW  (저장: $PW_FILE, git 제외). 게이트: curl -u admin:\$(cat $PW_FILE) …"
    ;;
  health)
    PW=$(cat docker/volumes/.admin-password 2>/dev/null || true)
    echo "--- app"; curl -fs ${PW:+-u admin:$PW} "http://localhost:${APP_PORT:-8083}/actuator/health" || echo "(app 미기동)"; echo
    echo "--- oracle"; docker exec georu-oracle bash -c "echo \"SET PAGESIZE 0 FEEDBACK OFF
SELECT 'DEMO tables=' || COUNT(*) FROM all_tables WHERE owner = 'DEMO';
SELECT 'DEMO.MEM_MEMBER=' || COUNT(*) FROM \\\"DEMO\\\".\\\"MEM_MEMBER\\\";\" | sqlplus -s ${ORACLE_APP_USER:-migrator}/${ORACLE_APP_PASSWORD:-migrator}@//localhost:1521/${ORACLE_PDB:-FREEPDB1}" || echo "(oracle 미기동)"
    echo "--- mysql"; docker exec georu-mysql mysql -uroot -p"${MYSQL_ROOT_PASSWORD:-password}" -N -e "SELECT CONCAT('tables=', COUNT(*)) FROM information_schema.tables WHERE table_schema='${MYSQL_DATABASE:-demo_tobe}'; SELECT CONCAT('tb_member=', COUNT(*)) FROM ${MYSQL_DATABASE:-demo_tobe}.tb_member;" 2>/dev/null || echo "(mysql 미기동)"
    echo "--- h2"; ls -la docker/volumes/data/operation/ 2>/dev/null || echo "(아직 생성 안 됨)"
    ;;
  *)
    sed -n '2,17p' "$0"
    ;;
esac
