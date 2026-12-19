# 🚀 georu 실행 스크립트

JAR 파일 실행 시 JVM 옵션을 적용하기 위한 스크립트 모음입니다.

> ⚠️ `bootRunLocal` Gradle 태스크의 jvmArgs는 JAR 빌드 후에는 적용되지 않습니다.  
> 이 스크립트를 사용하면 동일한 JVM 옵션으로 JAR를 실행할 수 있습니다.

---

## 📁 파일 목록

| 파일 | 환경 | 설명 |
|------|------|------|
| `run-local.ps1` | Windows (PowerShell) | 권장 - 파라미터 지원 |
| `run-local.bat` | Windows (CMD) | 호환용 |
| `run-local.sh` | Linux / Mac | Bash 스크립트 |

---

## 📏 사양 · 단계별 설정

스크립트 기본 힙 **16g 는 '최적' 단계**입니다. `-Xms` 와 `-Xmx` 가 같아서 기동 때부터 힙 전체를 잡으므로, PC 의 RAM 에 맞는 단계를 골라 힙을 지정하세요.

> 아래 표는 저장소 루트 [README.md › 시스템 요구 사항](../../../README.md#시스템-요구-사항)과 각 스크립트(`run-local.sh` · `run-local.ps1` · `run-local.bat` · `run-docker.sh`) 머리 주석과 **같은 값**입니다. 바꿀 때는 모두 함께 고치세요.

**하드웨어**

| 구분 | 최소 | 권장 | 최적 |
|---|---|---|---|
| 용도 | 데모 · 개발 · 플러그인 시험 | 리허설 · 중간 규모 본 이관 | 수억 건 대용량 본 이관 |
| CPU | 2코어 | 4코어 | 8코어 이상 |
| 메모리(RAM) | 4GB | 8GB | 24GB 이상 |
| 디스크 여유 | 5GB | 20GB SSD | 50GB 이상 SSD |
| 네트워크(앱↔DB) | 100Mbps | 1Gbps | 1Gbps 이상 · 같은 데이터센터 |

**단계별 설정값**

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
- 같은 단계라도 행이 넓으면(CLOB · 긴 문자열) 큐 용량을 한 단계 낮추세요. 확인하는 식은 [아래](../../../README.md#큐-writer--스케줄러를-켤-때)에 있습니다.

**단계별 실행 예**

| 단계 | Linux · macOS | Windows (PowerShell) | Windows (CMD) | Docker (`docker/.env`) |
|---|---|---|---|---|
| 최소 | `./run-scripts/run-local.sh local 2g` | `.\run-scripts\run-local.ps1 -HeapSize 2g` | `run-scripts\run-local.bat local 2g` | `APP_MEM_LIMIT=3g` |
| 권장 | `./run-scripts/run-local.sh local 4g` | `.\run-scripts\run-local.ps1 -HeapSize 4g` | `run-scripts\run-local.bat local 4g` | `APP_MEM_LIMIT=6g` |
| 최적 | `./run-scripts/run-local.sh prd 16g` | `.\run-scripts\run-local.ps1 -Profile prd -HeapSize 16g` | `run-scripts\run-local.bat prd 16g` | `APP_MEM_LIMIT=23g` |

힙 말고 다른 설정(Writer · 풀 · 큐)은 프로파일 yml(`application-<프로파일>.yml`)에 적습니다. 한 번만 바꿔 볼 때는 `SPRING_APPLICATION_JSON` 을 씁니다.

```bash
SPRING_APPLICATION_JSON='{"georu":{"batch":{"queue":{"writer-thread-count":6}},"datasource":{"target-m":{"hikari":{"maximum-pool-size":12}}}}}' \
  ./run-scripts/run-local.sh prd 16g
```

- 큐 Writer(`georu.batch.queue.enabled`)를 끄면 Writer · 큐 설정은 쓰이지 않으므로 한 단계 낮춰도 됩니다. 단 빠진 행 채우기 · 적재 재시도 · 미적재 감지가 빠지므로 본 이관에서는 켜 둡니다.
- 스케줄러(`georu.scheduler.enabled`)는 순간 최대 사양을 올리지 않습니다. 다만 오래 켜 두므로 디스크와 운영 저장소를 넉넉히 두고, 허용 시간대 안에 끝낼 처리량으로 단계를 고릅니다.
- OOM 이 나면 `logs/heapdump.hprof` 가 힙 크기만큼 생깁니다. 디스크는 힙의 2배 이상 비워 두세요.

---

## 🚀 사용법

### 1. 빌드 먼저 실행
```bash
.\gradlew :examples:demo:bootJar   (저장소 루트에서)
```

### 2. 스크립트로 실행

**PowerShell (권장)**
```powershell
# 기본 실행 (local 프로파일, 16GB 힙)
.\run-scripts\run-local.ps1

# 프로파일 지정
.\run-scripts\run-local.ps1 -Profile dev

# 힙 크기 변경
.\run-scripts\run-local.ps1 -HeapSize 8g

# 디버그 모드 (IDE에서 원격 디버깅 가능)
.\run-scripts\run-local.ps1 -Debug

# 조합 사용
.\run-scripts\run-local.ps1 -Profile dev -HeapSize 4g -Debug
```

**Batch (CMD)**
```batch
REM 기본 실행
run-scripts\run-local.bat

REM 프로파일 + 힙 크기 지정
run-scripts\run-local.bat dev 8g
```

**Bash (Linux/Mac)**
```bash
# 실행 권한 부여 (최초 1회)
chmod +x run-scripts/run-local.sh

# 기본 실행
./run-scripts/run-local.sh

# 프로파일 + 힙 크기 지정
./run-scripts/run-local.sh dev 8g
```

---

## ⚙️ 적용되는 JVM 옵션

### 메모리 설정
| 옵션 | 기본값 | 설명 |
|------|--------|------|
| `-Xms` | 16g | 초기 힙 크기 |
| `-Xmx` | 16g | 최대 힙 크기 |

### GC 설정 (ZGC)
| 옵션 | 설명 |
|------|------|
| `-XX:+UnlockExperimentalVMOptions` | 실험적 옵션 활성화 |
| `-XX:+UseZGC` | ZGC 사용 (저지연 GC) |

### OOM 처리
| 옵션 | 설명 |
|------|------|
| `-XX:+HeapDumpOnOutOfMemoryError` | OOM 시 힙 덤프 생성 |
| `-XX:HeapDumpPath=logs/heapdump.hprof` | 힙 덤프 저장 경로 |
| `-XX:+ExitOnOutOfMemoryError` | OOM 시 즉시 종료 |

### GC 로그
| 옵션 | 설명 |
|------|------|
| `-Xlog:gc*:file=logs/gc.log:...` | GC 로그 파일 저장 |
| `filecount=5,filesize=10m` | 5개 파일, 각 10MB 로테이션 |

### 기타
| 옵션 | 설명 |
|------|------|
| `-Dfile.encoding=UTF-8` | 인코딩 설정 |
| `-Dspring.profiles.active=local` | Spring 프로파일 |

---

## 🐛 디버그 모드

`-Debug` 옵션 사용 시 원격 디버깅이 활성화됩니다.

```
-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005
```

### IntelliJ IDEA 연결 방법
1. `Run` → `Edit Configurations`
2. `+` → `Remote JVM Debug`
3. Host: `localhost`, Port: `5005`
4. `Debug` 버튼 클릭

---

## 📂 생성되는 로그 파일

```
logs/
├── gc.log              # GC 로그
├── gc-phases.log       # GC 단계별 상세 로그
└── heapdump.hprof      # OOM 발생 시 힙 덤프
```

---

## 🔧 커스터마이징

### 힙 크기 권장값

| 데이터 규모 | 권장 힙 | 예시 |
|-------------|---------|------|
| 소규모 (10만건 이하) | 2g ~ 4g | `-HeapSize 4g` |
| 중규모 (100만건) | 4g ~ 8g | `-HeapSize 8g` |
| 대규모 (1000만건) | 8g ~ 16g | `-HeapSize 16g` |
| 초대규모 (1억건+) | 16g ~ 32g | `-HeapSize 32g` |

### G1GC로 변경하려면

스크립트의 ZGC 옵션을 아래로 교체:
```
-XX:+UseG1GC
-XX:MaxGCPauseMillis=200
```

