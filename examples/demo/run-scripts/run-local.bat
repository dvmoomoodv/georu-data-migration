@echo off
chcp 65001 > nul
setlocal EnableDelayedExpansion

REM ============================================================================
REM georu Local Execution Script (Batch)
REM ============================================================================
REM Usage: run-scripts\run-local.bat [profile] [heap] [logLevel]
REM        run-scripts\run-local.bat dev
REM        run-scripts\run-local.bat local 8g
REM        run-scripts\run-local.bat local 16g DEBUG
REM ============================================================================
REM ----------------------------------------------------------------------------
REM Sizing tiers (one app server, source/target DBs excluded)
REM   Same values as the root README.md 'System requirements' section. When changing, update README and all run scripts
REM
REM   Item                 Setting key                                          Minimum    Recommended  Optimal
REM   Use                  -                                                    demo/dev   rehearsal    large migration
REM   CPU / RAM            -                                                    2c / 4GB   4c / 8GB     8c+ / 24GB+
REM   Free disk            -                                                    5GB        20GB SSD     50GB+ SSD
REM   JVM heap (Xms=Xmx)   HEAP argument of this script                         2g         4g~6g        16g (default)
REM   Container memory     APP_MEM_LIMIT (heap = limit x 70 pct)               3g (def)   6g~8g        23g
REM   Writer threads W     georu.batch.queue.writer-thread-count                2          4 (default)  6
REM   Queue capacity       georu.batch.queue.capacity                           100000     500000 (def) 1000000
REM   Flush size           georu.batch.queue.flush-size                         2000       5000 (def)   5000
REM   Batch insert size    georu.batch.queue.batch-insert-size                  500        500 (def)    1000
REM   Chunk size           chunkSize field of the run request                   200        200 (def)    500~1000
REM   Fetch size           georu.datasource.{source}.mybatis.configuration.default-fetch-size  1000  1000 (def)  1000
REM   Source pool (J*2+2)  georu.datasource.{source}.hikari.maximum-pool-size   4          6            8
REM   Target pool (J*W+2)  georu.datasource.{target}.hikari.maximum-pool-size   4          8            12~20
REM   Operation pool       georu.datasource.operation.hikari.maximum-pool-size  5 (def)    5 (def)      8
REM   Excel cell limit     georu.excel.xlsx-max-cells                           500000     1000000      3000000
REM
REM   - J = concurrent runs = 1 (execution gate). When changing W, change the target pool too. Target DB max_connections at least sum of pools
REM   - Keep heap at most 2/3 of RAM. Heap needed ~= 1GB + (capacity + W x flush-size x 2) x row size (1~2KB, wide rows 5KB+)
REM   - Queue writer off (georu.batch.queue.enabled=false): W / queue settings unused, one tier lower is fine.
REM       But key filter (fill missing rows), write retry and unwritten-row check are lost: keep it on for real migrations
REM   - Scheduler (georu.scheduler.enabled) does not raise peak sizing (one run at a time). It runs unattended for long:
REM       leave room for disk / operation store, and pick the tier by throughput needed inside the allowed time window
REM   - On OOM, logs/heapdump.hprof is written at heap size. Keep free disk at least heap x 2
REM   - Put setting keys in the profile yml (application-{profile}.yml). For a one-off try, use the env var
REM       SPRING_APPLICATION_JSON='{"georu":{"batch":{"queue":{"writer-thread-count":6}}}}'
REM   - This script's 16g HEAP default is the 'Optimal' tier. With less than 24GB RAM, lower it:
REM       Minimum run-scripts\run-local.bat local 2g   Recommended run-scripts\run-local.bat local 4g
REM ----------------------------------------------------------------------------

set PROFILE=%1
set HEAP_SIZE=%2
set LOG_LEVEL=%3

if "%PROFILE%"=="" set PROFILE=local
if "%HEAP_SIZE%"=="" set HEAP_SIZE=16g
if "%LOG_LEVEL%"=="" set LOG_LEVEL=INFO

echo ============================================
echo georu Application Launcher
echo ============================================

REM Change to project root
cd /d "%~dp0.."

REM Find JAR file
set JAR_FILE=
for /f "delims=" %%i in ('dir /b /o-d build\libs\*.jar 2^>nul ^| findstr /v "\-plain.jar"') do (
    if not defined JAR_FILE set JAR_FILE=build\libs\%%i
)

if not defined JAR_FILE (
    echo [ERROR] JAR file not found.
    echo [TIP] Run build first (repo root): gradlew :examples:demo:bootJar
    exit /b 1
)

echo [JAR] %JAR_FILE%
echo [Profile] %PROFILE%
echo [Heap] %HEAP_SIZE%
echo [LogLevel] %LOG_LEVEL%

REM Create logs directory
if not exist logs mkdir logs

REM JVM options
set JVM_OPTS=-Xms%HEAP_SIZE% -Xmx%HEAP_SIZE%
set JVM_OPTS=%JVM_OPTS% -XX:+UnlockExperimentalVMOptions -XX:+UseZGC
set JVM_OPTS=%JVM_OPTS% -Dfile.encoding=UTF-8
set JVM_OPTS=%JVM_OPTS% -XX:+HeapDumpOnOutOfMemoryError
set JVM_OPTS=%JVM_OPTS% -XX:HeapDumpPath=logs/heapdump.hprof
set JVM_OPTS=%JVM_OPTS% -XX:+ExitOnOutOfMemoryError
set JVM_OPTS=%JVM_OPTS% -Xlog:gc*:file=logs/gc.log:time,uptime,level,tags:filecount=5,filesize=10m
set JVM_OPTS=%JVM_OPTS% -Xlog:gc+phases=debug:file=logs/gc-phases.log:time,uptime:filecount=3,filesize=5m
set JVM_OPTS=%JVM_OPTS% -Dspring.profiles.active=%PROFILE%
set JVM_OPTS=%JVM_OPTS% -Dlogging.level.root=%LOG_LEVEL%

echo.
echo Starting application...
echo ============================================

java %JVM_OPTS% -jar %JAR_FILE%

exit /b %ERRORLEVEL%
