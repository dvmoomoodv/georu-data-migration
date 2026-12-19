<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/georu-data-migration-logo-dark.svg">
  <img src="docs/assets/georu-data-migration-logo-light.svg" alt="Georu Data Migration" width="540">
</picture>

**거룻배처럼, 데이터를 조금씩 나눠 안전하게 나르는 DB 이관 프레임워크**

Spring Batch 위에서 소스 DB 를 읽고, SQL 과 Java 로 바꾸고, 타겟 DB 에 싣습니다.<br>
실행 전 안전장치 · 단계별 테스트 · 진행률 · 보고서 · 운영 UI 까지 한 번에.

[![CI](https://github.com/dvmoomoodv/georu-data-migration/actions/workflows/ci.yml/badge.svg)](https://github.com/dvmoomoodv/georu-data-migration/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)
![Java 17](https://img.shields.io/badge/Java-17-orange.svg)
![Spring Boot 3.2](https://img.shields.io/badge/Spring%20Boot-3.2-6db33f.svg)
![Status](https://img.shields.io/badge/status-0.x%20(beta)-yellow.svg)

[시스템 요구 사항](#시스템-요구-사항) · [빠른 시작](#빠른-시작) · [첫 이관 만들기](#첫-이관-만들기) · [문서](#문서) · [기여](#기여)

</div>

---

## 이름: 거루(거룻배)

**거루**는 돛을 달지 않은 작은 배, 거룻배입니다. 큰 배가 닿지 못하는 곳까지 노를 저어 짐을 조금씩 나눠 날랐습니다.

Georu 도 같은 방식으로 일합니다. 큰 DB 를 한 번에 옮기지 않고 **청크(기본 200건) 단위로 나눠**, 한 번에 한 척씩, 출발 전에 점검하고 도착할 때마다 기록하며 나릅니다.

## 왜 Georu 인가

시스템을 바꿀 때마다 이관은 SQL 스크립트 묶음과 엑셀 대사표로 다시 만들어집니다. 그리고 매번 같은 사고가 납니다. 두 사람이 동시에 돌리고, 테스트하다 운영 데이터를 덮고, 몇 건이 빠졌는지 끝나고 나서야 압니다.

Georu 는 실제 이관 프로젝트 두 곳(Oracle → MySQL, MSSQL → MySQL)에서 쓰던 엔진을 업체 코드와 분리해 공개한 것입니다. 사람이 쓰는 것은 **변환 규칙(SQL · Java)** 뿐이고, 실행 · 안전장치 · 기록 · 보고는 프레임워크가 맡습니다.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/how-it-works-dark.svg">
  <img src="docs/assets/how-it-works-light.svg" alt="소스 DB 를 청크로 나눠 읽기 · 바꾸기 · 싣기를 거쳐 타겟 DB 로 나르고, 진행과 결과를 운영 저장소에 남긴다" width="100%">
</picture>

## 특징

**안전하게**
- **실행 게이트**: 시스템 전체에서 한 번에 하나만 실행합니다. 다른 실행이 돌고 있으면 거절합니다(409).
- **실행 전 점검**: 컬럼 길이 · NOT NULL · 타입 · PK 중복을 미리 봅니다. 타겟에 기존 데이터가 있으면 경고하고 멈춥니다.
- **테스트 모드 4단계**: `READER_TEST` → `PROCESSOR_TEST` → `WRITER_TEST`(최대 100건) → `NORMAL`.
- **지우지 않습니다**: 제품은 TRUNCATE · DELETE 를 실행하지 않습니다. 정리는 사람이 합니다.

**코드로**
- 테이블 하나에 사람이 쓰는 파일은 **Source SQL · Target SQL · Processor(필요할 때만)** 세 개입니다. Reader · Writer · Strategy 는 엔진이 만듭니다.
- 변환 규칙이 MyBatis SQL 과 Java 이므로 버전 관리 · 코드 리뷰 · 단위 테스트를 그대로 씁니다.
- 여러 DataSource, N:1 병합, 1:N 복제, 다른 DB 값 결합(`SourceLookup`), 시퀀스 채번을 지원합니다.

**보이게**
- 청크별 진행률, 실행 이력(요청 JSON 포함), 로그 · 오류, 빠진 행 채우기.
- 보고서 JSON · CSV · XLSX · PDF, 텔레그램 · UI 알림, 시스템 부하 추이.
- 운영 UI(`/ui`)와 REST API(Swagger). 로그인 · 메뉴별 권한(조회 · 실행)을 갖춥니다.

**도구**
- 이관 설계: TOBE 정의 xlsx → 코드 초안 zip, 이름 기준 관계 분석, 매핑 정의서 초안.
- 엑셀 이관: 타겟 컬럼 형식의 xlsx · csv 를 올려 같은 파이프라인으로 적재.

## 시스템 요구 사항

앱은 JVM 하나로 돕니다. 사양은 소스 · 타겟 DB 를 뺀 **앱 서버 1대** 기준입니다. 데모처럼 DB 를 같은 PC 의 Docker 로 띄우면 아래 [데모 환경](#데모-환경-docker) 만큼 더 필요합니다.

**하드웨어**

| 구분 | 최소 | 권장 | 최적 |
|---|---|---|---|
| 용도 | 데모 · 개발 · 플러그인 시험 | 리허설 · 중간 규모 본 이관 | 수억 건 대용량 본 이관 |
| CPU | 2코어 | 4코어 | 8코어 이상 |
| 메모리(RAM) | 4GB | 8GB | 24GB 이상 |
| 디스크 여유 | 5GB | 20GB SSD | 50GB 이상 SSD |
| 네트워크(앱↔DB) | 100Mbps | 1Gbps | 1Gbps 이상 · 같은 데이터센터 |

**단계별 설정값**

하드웨어 단계에 맞춰 아래 값을 함께 바꿉니다. 실행 스크립트(`examples/demo/run-scripts/*`) · `docker/.env` 의 주석에도 같은 표가 있습니다. 값을 바꿀 때는 이 표와 그 주석을 같이 고치세요.

| 항목 | 설정 키 | 최소 | 권장 | 최적 |
|---|---|---|---|---|
| JVM 힙 (`-Xms` = `-Xmx`) | 실행 스크립트 HEAP 인자 | `2g` | `4g`~`6g` | `16g` (스크립트 기본값) |
| 컨테이너 메모리 한도 | `APP_MEM_LIMIT` (힙 = 한도 × 70%) | `3g` (기본값) | `6g`~`8g` | `23g` |
| Writer 스레드 `W` | `georu.batch.queue.writer-thread-count` | 2 | 4 (기본값) | 6 (`prd` 기본값) |
| 큐 용량 | `georu.batch.queue.capacity` | 100,000 | 500,000 (기본값) | 1,000,000 |
| flush 건수 (스레드당) | `georu.batch.queue.flush-size` | 2,000 | 5,000 (기본값) | 5,000 |
| 배치 INSERT 단위 | `georu.batch.queue.batch-insert-size` | 500 | 500 (기본값) | 1,000 |
| 청크 크기 | 실행 요청의 `chunkSize` | 200 | 200 (기본값) | 500~1,000 |
| fetch 크기 | `georu.datasource.<소스>.mybatis.configuration.default-fetch-size` · Oracle `defaultRowPrefetch` | 1,000 | 1,000 (기본값) | 1,000 (청크 크기 이상) |
| 소스 풀 (`J×2+2`) | `georu.datasource.<소스>.hikari.maximum-pool-size` | 4 | 6 | 8 |
| 타겟 풀 (`J×W+2`) | `georu.datasource.<타겟>.hikari.maximum-pool-size` | 4 | 8 | 12~20 |
| 운영 저장소 풀 | `georu.datasource.operation.hikari.maximum-pool-size` | 5 (기본값) | 5 (기본값) | 8 |
| 엑셀 셀 상한 | `georu.excel.xlsx-max-cells` | 500,000 (기본값) | 1,000,000 | 3,000,000 |

- `J` 는 동시에 도는 이관 수입니다. 실행 게이트 때문에 늘 1입니다. 풀은 식으로 나온 값에 여유를 조금 더한 크기입니다. 데모 프로파일 기본값은 `docker` 소스 4 · 타겟 8, `dev` 6 · 12, `prd` 8 · 20 입니다.
- **W 를 바꾸면 타겟 풀도 같이 바꿉니다.** 타겟 풀이 `W+2` 보다 작으면 Writer 가 커넥션을 기다립니다. 타겟 DB 의 `max_connections` 는 모든 풀 합계보다 커야 합니다. 배치 INSERT 를 1,000 으로 올리면 MySQL `max_allowed_packet`(데모 64M)도 확인하세요.
- 청크를 키우면 페이지 조회 횟수와 청크 기록 행 수가 줄어 빨라집니다. 대신 실패했을 때 다시 돌리는 단위도 커집니다.
- 엑셀 셀 상한은 힙 2GB 에 50만 셀이라는 기본 기준을 힙에 비례해 늘린 값입니다. 경고 기준 `xlsx-recommended-cells`(기본 20만)도 같은 비율로 올리세요.
- 같은 단계라도 행이 넓으면(CLOB · 긴 문자열) 큐 용량을 한 단계 낮추세요. 확인하는 식은 [아래](#큐-writer--스케줄러를-켤-때)에 있습니다.

**설정을 넣는 곳**: 운영에서는 프로파일 yml(`application-<프로파일>.yml`)에 적습니다. 한 번만 바꿔 볼 때는 환경변수 `SPRING_APPLICATION_JSON` 을 씁니다.

```bash
SPRING_APPLICATION_JSON='{"georu":{"batch":{"queue":{"writer-thread-count":6}},"datasource":{"target-m":{"hikari":{"maximum-pool-size":12}}}}}' \
  ./run-scripts/run-local.sh prd 16g
```

**이 숫자가 나온 이유**

- **CPU**: 이관 1건이 돌 때 Reader 1개, Writer `W`개(`georu.batch.queue.writer-thread-count`), ZGC 의 동시 수집 스레드가 함께 움직입니다. 실행 게이트 때문에 이관은 한 번에 하나뿐이므로, 코어는 `W + 2` 정도면 충분합니다.
- **메모리**: Reader 와 Writer 사이 큐(`georu.batch.queue.capacity`, 기본 50만 건)가 힙에 올라갑니다. 행이 크거나 타겟이 느리면 큐가 차므로 힙이 가장 먼저 모자랍니다. 엑셀(xlsx) 업로드는 POI 가 워크북 전체를 메모리에 올립니다. 기본 상한 `xlsx-max-cells: 500000` 은 힙 약 2GB 를 기준으로 잡은 값이니, 힙을 늘리면 이 값도 맞춰 올리세요.
- **RAM 과 힙의 차이**: 힙 밖에서도 메타스페이스, 스레드 스택, JDBC 버퍼가 메모리를 씁니다. RAM 은 힙의 1.5배 이상으로 잡으세요. 컨테이너는 `-XX:MaxRAMPercentage=70.0` 으로 한도의 70%를 힙으로 씁니다.
- **디스크**: `-XX:+HeapDumpOnOutOfMemoryError` 가 켜져 있어 OOM 이 나면 **힙 크기만 한 덤프 파일**이 `logs/` 에 생깁니다. 여기에 GC · 앱 로그, 보고서 내보내기(`data/exports`, 72시간 보관), 엑셀 업로드 파일, 내장 H2 운영 저장소까지 쌓이므로 힙의 2배 이상을 비워 두세요.
- **네트워크 · DB**: 처리 속도는 앱보다 DB 와 네트워크 지연에서 갈립니다. 대용량이면 앱을 DB 와 같은 망에 두세요. 커넥션 풀은 소스 `J×2+2`, 타겟 `J×W+2`(J=1) 이상으로 잡습니다.

### 큐 Writer · 스케줄러를 켤 때

위 표는 데모 설정과 같이 **큐 Writer 켬 · 스케줄러 끔**을 기준으로 잡았습니다. 두 기능을 켜고 끄면 기준이 이렇게 달라집니다.

| 설정 | 사양에 주는 영향 | 바뀌는 기준 |
|---|---|---|
| 큐 Writer 켬 `georu.batch.queue.enabled=true` (데모 기본값, 코드 기본값은 `false`) | Reader 와 Writer `W`개가 따로 돌아 CPU · 메모리 · 타겟 커넥션을 가장 많이 씁니다 | 위 표 그대로. 힙은 아래 식으로 확인합니다 |
| 큐 Writer 끔 | 청크(200건)를 읽은 스레드가 바로 씁니다. 큐가 없고 Writer 스레드도 없습니다 | 한 단계 낮춰도 됩니다(권장 → 2코어 · 힙 2GB). 대신 느려지고, 아래 기능이 빠집니다 |
| 스케줄러 켬 `georu.scheduler.enabled=true` (`prd` 기본값) | 실행 게이트 때문에 이관은 여전히 한 번에 하나뿐입니다. 순간 최대 사용량은 그대로입니다 | CPU · 힙은 그대로입니다. 오래 켜 두는 만큼 **디스크 · 운영 저장소**와 **처리 속도** 기준이 올라갑니다 |

**큐 Writer 를 켰을 때 필요한 힙**

```
필요 힙 ≈ 1GB(앱 기본) + (capacity + W × flush-size × 2) × 행 하나의 힙 크기
기본값   = 1GB + (500,000 + 4 × 5,000 × 2) × 1~2KB ≈ 1.5 ~ 2.1GB
```

행 하나는 보통 1~2KB 이고, CLOB · 긴 문자열이 많은 넓은 행은 5KB 를 넘습니다. 넓은 테이블을 옮기거나 힙이 2GB 뿐이면 `georu.batch.queue.capacity` 를 10만 건 정도로 줄이세요. 큐가 가득 차면 Reader 가 자리가 날 때까지 기다리므로(back-pressure), 타겟이 받아 주는 속도만 충분하면 처리 속도는 크게 떨어지지 않습니다. 다만 **30초 동안 자리가 나지 않으면 Step 이 실패**합니다(`Queue offer timeout`). 타겟이 느려 이 오류가 나면 capacity 를 줄이기보다 Writer 를 늘리거나 타겟 부하를 먼저 보세요. Writer 를 늘리면 타겟 커넥션 풀(`J×W+2`)과 타겟 DB 부하도 같이 늘어납니다.

**큐 Writer 를 끄면 빠지는 것**: 아래 기능은 큐 Writer 위에서만 동작하므로, 운영 본 이관에서는 켜 두는 것을 권합니다.
- 타겟 키 거르기: 빠진 행 채우기, 연결이 끊겨 다시 시도할 때 이미 들어간 행 건너뛰기
- 적재 자동 재시도(`write-retry-*`)
- 미적재 건수를 확인해 Step 을 FAILED 로 처리하기(`fail-fast`)

**스케줄러를 켰을 때**
- 재개 스케줄러는 주기(기본 10분)마다 운영 저장소에서 멈춘 Job 을 찾습니다. CPU 는 거의 쓰지 않습니다. 다만 테이블이 많고 운영 저장소가 느리면 확인 시간이 길어지고, 2초를 넘기면 경고 로그가 남습니다.
- 사람 없이 며칠씩 켜 두게 됩니다. 그동안 청크 기록, 시스템 지표(5분마다 1행), 로그가 쌓이므로 **디스크를 권장 이상(20GB+)** 으로 잡으세요. 운영 저장소는 내장 H2 보다 외부 MySQL(`prd` 방식)을 권합니다.
- 시간 윈도우와 함께 쓰면 **허용 시간대 안에 끝낼 처리량**이 사양을 정합니다. 예를 들어 21:00~08:00(11시간) 안에 끝내야 하는 양이 권장 사양의 처리량을 넘으면 최적 사양으로 올리거나 Writer 를 늘리세요. 단, 타겟 DB 가 받쳐 줘야 합니다.
- 앱이 계속 떠 있어야 합니다. Linux 서버(systemd · 컨테이너 `restart: unless-stopped`)를 권장합니다. 노트북처럼 절전 모드로 들어가는 PC 에서는 쓰지 마세요.

### 운영체제별

| | Windows | Linux | macOS |
|---|---|---|---|
| OS | Windows 10 22H2 · 11 (64비트), Windows Server 2019 이상 | x86_64 · arm64, glibc 기반 배포판(Ubuntu 22.04+, RHEL/Rocky 8+ 등) | macOS 13 이상 (Apple Silicon · Intel) |
| JDK | Temurin 17 (17.0.21 이상) | Temurin 17 (17.0.21 이상) | Temurin 17 (17.0.21 이상) |
| 실행 | `run-local.ps1`(권장) · `run-local.bat` | `run-local.sh` · Docker | `run-local.sh` · Docker |
| Docker | Docker Desktop + **WSL2 백엔드** | Docker Engine 24+ · Compose v2 | Docker Desktop (또는 OrbStack · Colima) |
| 운영 서버 | 가능 | **권장** | 개발 · 데모 용도 권장 |

- **Windows**: `run-docker.sh` 는 Bash 스크립트라 WSL2 나 Git Bash 에서 실행합니다. 실행 스크립트의 기본 힙이 16GB 이므로 RAM 이 적으면 `-HeapSize 4g` 처럼 줄여서 띄우세요. 콘솔 한글이 깨지면 `chcp 65001` 을 먼저 실행합니다.
- **Linux**: 운영에 가장 알맞습니다. 힙이 16GB 이상이면 Large Pages(`-XX:+UseLargePages`)를 켤 수 있습니다. 컨테이너로 띄울 때는 `mem_limit`(기본 3g)을 원하는 힙 ÷ 0.7 로 올리세요.
- **macOS**: Docker Desktop 의 메모리 한도(설정 › Resources)가 컨테이너 합계보다 커야 합니다. Apple Silicon 에서도 Oracle(`gvenzl/oracle-free`) · MySQL · 앱은 네이티브로 돕니다. 여러 DB 예제의 `mssql-init` 만 amd64 에뮬레이션이라 느립니다.

### 데모 환경 (Docker)

데모를 한 PC 에서 돌릴 때 컨테이너 메모리 한도의 합입니다. 이 값에 OS 와 Docker 자체가 쓰는 양을 더해 RAM 을 잡으세요.

| 구성 | 컨테이너 한도 합계 | 권장 RAM | 디스크 여유 |
|---|---|---|---|
| 기본 데모 (앱 3g + Oracle 3g + MySQL 1g) | 약 7GB | 8GB 이상 (Docker 에 7GB 이상 할당) | 15GB |
| 여러 DB 예제 포함 (`xdb`: + PostgreSQL · SQL Server · MariaDB) | 약 10GB | 16GB 이상 | 20GB |

디스크에는 이미지(Oracle Free 약 2GB 포함), Gradle 빌드 캐시, DB 볼륨이 들어갑니다. 빌드는 Gradle JVM 에 2GB(`org.gradle.jvmargs=-Xmx2g`)를 씁니다.

## 빠른 시작

Docker(Compose v2)와 메모리 8GB 이상이면 데모를 바로 돌려 볼 수 있습니다. 데모는 Oracle `DEMO` 12 테이블을 MySQL `demo_tobe` 로 옮깁니다.

```bash
git clone https://github.com/dvmoomoodv/georu-data-migration.git
cd georu-data-migration/examples/demo
cp docker/.env.example docker/.env
./run-scripts/run-docker.sh db       # Oracle + MySQL (Oracle 첫 기동 3~5분, 데모 데이터 자동 적재)
./run-scripts/run-docker.sh build    # 앱 이미지 빌드
./run-scripts/run-docker.sh up       # → http://localhost:8083
```

처음 접속하면 관리자 계정을 만드는 화면이 나옵니다. 로그인한 뒤 **안내서 → 데모 시작 가이드**를 따라 12 테이블을 차례로 옮기고, 건수 · 채번 범위를 가이드의 표와 비교해 보세요.

| 접속 | 주소 |
|---|---|
| 운영 UI | http://localhost:8083/ui |
| 안내서 | http://localhost:8083/ui/guide |
| Swagger | http://localhost:8083/swagger-ui/index.html (관리자) |
| Health | http://localhost:8083/actuator/health |

UI 없이 API 로도 실행할 수 있습니다. 먼저 Reader 만 5건 읽어 소스 SQL 을 확인합니다(적재 없음).

```bash
curl -u admin:<비밀번호> -X POST http://localhost:8083/api/migrate/table \
  -H "Content-Type: application/json" -d '{
    "pluginName": "demo.member", "tableName": "tb_member_grade",
    "tenantLevel1": "DEMO", "tenantLevel2": "DEMO", "tenantLevel3": "DEMO", "tenantLevel4": "DEMO", "tenantLevel5": "DEMO",
    "testMode": "READER_TEST", "testMaxItems": 5 }'
```

> `testMode` 를 빼면 `NORMAL`(전량 적재)입니다. 테스트할 때는 반드시 적으세요.

## 첫 이관 만들기

앱은 스타터 하나에 의존합니다. 엔진 · API · 운영 UI 는 자동 설정이 등록합니다.

```groovy
dependencies {
    implementation 'com.georu:georu-spring-boot-starter:0.0.2'
    testImplementation 'com.georu:georu-test:0.0.2'
}
```

> 아직 Maven Central 에 배포하지 않았습니다. 지금은 `./gradlew publishAllPublicationsToBundleRepository` 로 만든 `build/repo` 를 앱 저장소의 `libs/` 에 넣어 씁니다. 자세한 방법은 안내서(`/ui/guide`)의 시작하기를 보세요.

업무 단위(플러그인)마다 카탈로그 클래스 하나에 옮길 테이블을 적습니다. 이름은 모두 **타겟(TOBE) 테이블** 기준입니다.

```java
@GeoruPlugin(name = "demo.member", description = "회원", source = "oracle", target = "mysql")
public class DemoMemberPlugin implements TableCatalog {
    public List<TableDef> tables() {
        return List.of(
            TableDef.of("tb_member_grade", TbMemberGradeSourceDto.class, TbMemberGradeTargetDto.class)
                    .processor(TbMemberGradeProcessor.class),
            TableDef.of("tb_member", TbMemberSourceDto.class, TbMemberTargetDto.class)
                    .processor(TbMemberProcessor.class));
    }
}
```

테이블마다 Source SQL(`selectTotalCount` · `selectPageData`)과 Target SQL(`insertData`)을 MyBatis XML 로 쓰고, 변환 · 검증이 필요하면 `AbstractItemProcessor` 를 상속한 Processor 를 붙입니다. 전체 예는 [`examples/demo`](examples/demo)에 있습니다.

`georu-test` 로 여러 DataSource 를 H2 로 띄워 단위 하나를 실제 Step 으로 시험할 수 있습니다.

```java
try (GeoruTestDataSources dbs = GeoruTestDataSources.h2("source-m", "source-1", "target-m")) {
    dbs.jdbc("source-1").execute("CREATE TABLE BR_MEMBER (...); INSERT INTO BR_MEMBER ...");
    dbs.jdbc("target-m").execute("CREATE TABLE stg_member_all (...)");
    try (GeoruTestDataSources.Context ctx = dbs.start(MyCatalog.class)) {
        assertThat(ctx.run("stg_member_br").getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }
    assertThat(dbs.count("target-m", "stg_member_all")).isEqualTo(280);
}
```

## 문서

| 문서 | 내용 |
|---|---|
| 운영 UI › 안내서 (`/ui/guide`) | 데모 · 새 테이블 추가 · 매핑 규칙 · 여러 DataSource · JDBC 드라이버 · 다시 돌리기 · 문제 해결 ([원문](georu-api/src/main/resources/guides)) |
| [CHANGELOG.md](CHANGELOG.md) | 버전마다 바뀐 공개 API 와 옮기는 방법 |
| Swagger (`/swagger-ui/index.html`) | 모든 REST API 의 요청 · 응답 · 필드 설명 |

## 저장소 구조

```
georu-core/                       엔진: 실행 게이트 · Strategy · 실행 전 점검 · 채번 · 시나리오 · 운영 저장소
georu-api/                        REST API · 보고서(CSV · XLSX · PDF) · 안내서
georu-codegen/                    이관 설계 도구 (코드 생성 · 관계 분석 · 매핑 정의서)
georu-ui/                         운영 UI (Thymeleaf) · 로그인 · 권한
georu-spring-boot-autoconfigure/  자동 설정
georu-spring-boot-starter/        앱이 의존하는 묶음
georu-test/                       플러그인 테스트 도구
examples/demo/                    데모 앱 · 로컬 Docker DB 환경
```

## 기술 스택

Java 17 · Spring Boot 3.2 · Spring Batch 5 · MyBatis 3 · Thymeleaf · springdoc OpenAPI · Apache POI · openhtmltopdf.
DB 종류는 JDBC URL 로 판단합니다. 데모는 Oracle → MySQL 이고, 여러 DB 예제(`xdb`)는 PostgreSQL · SQL Server → MariaDB 를 함께 돌립니다.

## 지금 상태

- **0.x 베타**입니다. 1.0 전까지 공개 API 와 설정 키가 바뀔 수 있고, 바뀔 때는 CHANGELOG 에 옮기는 방법을 적습니다.
- 실행 게이트는 프로세스 안에서만 유효합니다. 앱 1대 운영을 전제로 합니다.
- 실행 전 점검과 시퀀스 동기화는 타겟 접속의 기본 DB 에서 테이블을 찾습니다.

## 기여

이슈 · 문서 수정 · 코드 기여 모두 환영합니다. 시작하기 전에 [CONTRIBUTING.md](CONTRIBUTING.md)와 [행동 강령](CODE_OF_CONDUCT.md)을 읽어 주세요. 보안 취약점은 공개 이슈 대신 [SECURITY.md](SECURITY.md)의 절차로 알려 주세요.

## 라이선스

[Apache License 2.0](LICENSE). 포함된 서드파티 자원은 [NOTICE](NOTICE)에 있습니다.
