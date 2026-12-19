#!/usr/bin/env pwsh
# ============================================================================
# georu Local Execution Script (PowerShell)
# ============================================================================
# Usage: .\run-scripts\run-local.ps1
#        .\run-scripts\run-local.ps1 -Profile dev
#        .\run-scripts\run-local.ps1 -JarPath "custom-path.jar"
# ============================================================================
# ----------------------------------------------------------------------------
# Sizing tiers (one app server, source/target DBs excluded)
#   Same values as the root README.md 'System requirements' section. When changing, update README and all run scripts
#
#   Item                 Setting key                                          Minimum    Recommended  Optimal
#   Use                  -                                                    demo/dev   rehearsal    large migration
#   CPU / RAM            -                                                    2c / 4GB   4c / 8GB     8c+ / 24GB+
#   Free disk            -                                                    5GB        20GB SSD     50GB+ SSD
#   JVM heap (Xms=Xmx)   HEAP argument of this script                         2g         4g~6g        16g (default)
#   Container memory     APP_MEM_LIMIT (heap = limit x 70%)                   3g (def)   6g~8g        23g
#   Writer threads W     georu.batch.queue.writer-thread-count                2          4 (default)  6
#   Queue capacity       georu.batch.queue.capacity                           100000     500000 (def) 1000000
#   Flush size           georu.batch.queue.flush-size                         2000       5000 (def)   5000
#   Batch insert size    georu.batch.queue.batch-insert-size                  500        500 (def)    1000
#   Chunk size           chunkSize field of the run request                   200        200 (def)    500~1000
#   Fetch size           georu.datasource.<source>.mybatis.configuration.default-fetch-size  1000  1000 (def)  1000
#   Source pool (J*2+2)  georu.datasource.<source>.hikari.maximum-pool-size   4          6            8
#   Target pool (J*W+2)  georu.datasource.<target>.hikari.maximum-pool-size   4          8            12~20
#   Operation pool       georu.datasource.operation.hikari.maximum-pool-size  5 (def)    5 (def)      8
#   Excel cell limit     georu.excel.xlsx-max-cells                           500000     1000000      3000000
#
#   - J = concurrent runs = 1 (execution gate). When changing W, change the target pool too. Target DB max_connections >= sum of pools
#   - Keep heap <= 2/3 of RAM. Heap needed ~= 1GB + (capacity + W x flush-size x 2) x row size (1~2KB, wide rows 5KB+)
#   - Queue writer off (georu.batch.queue.enabled=false): W / queue settings unused, one tier lower is fine.
#       But key filter (fill missing rows), write retry and unwritten-row check are lost: keep it on for real migrations
#   - Scheduler (georu.scheduler.enabled) does not raise peak sizing (one run at a time). It runs unattended for long:
#       leave room for disk / operation store, and pick the tier by throughput needed inside the allowed time window
#   - On OOM, logs/heapdump.hprof is written at heap size. Keep free disk >= heap x 2
#   - Put setting keys in the profile yml (application-<profile>.yml). For a one-off try, use the env var
#       SPRING_APPLICATION_JSON='{"georu":{"batch":{"queue":{"writer-thread-count":6}}}}'
#   - This script's 16g HEAP default is the 'Optimal' tier. With less than 24GB RAM, lower it:
#       Minimum .\run-scripts\run-local.ps1 -HeapSize 2g   Recommended .\run-scripts\run-local.ps1 -HeapSize 4g
# ----------------------------------------------------------------------------

param(
    [string]$Profile = "local",
    [string]$JarPath = "",
    [string]$HeapSize = "16g",
    [string]$LogLevel = "INFO",
    [string]$PackageLogLevel = "",
    [switch]$Debug,
    [switch]$Help
)

# Help
if ($Help) {
    Write-Host @"
georu Local Execution Script

Usage:
    .\run-scripts\run-local.ps1 [options]

Options:
    -Profile         Spring profile (default: local)
    -JarPath         JAR file path (default: auto-detect)
    -HeapSize        Heap memory size (default: 16g)
    -LogLevel        Root log level (default: INFO)
    -PackageLogLevel Package log level (e.g., com.georu=DEBUG)
    -Debug           Enable debug mode (port: 5005)
    -Help            Show help

Examples:
    .\run-scripts\run-local.ps1
    .\run-scripts\run-local.ps1 -Profile dev -HeapSize 8g
    .\run-scripts\run-local.ps1 -LogLevel DEBUG
    .\run-scripts\run-local.ps1 -PackageLogLevel "com.georu=TRACE"
    .\run-scripts\run-local.ps1 -Debug
"@
    exit 0
}

# Change to project root directory
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
Set-Location $ProjectRoot

Write-Host "============================================" -ForegroundColor Cyan
Write-Host "georu Application Launcher" -ForegroundColor Cyan
Write-Host "============================================" -ForegroundColor Cyan

# Find JAR file
if ([string]::IsNullOrEmpty($JarPath)) {
    $JarPath = Get-ChildItem -Path "build/libs" -Filter "*.jar" -Exclude "*-plain.jar" |
               Sort-Object LastWriteTime -Descending |
               Select-Object -First 1 -ExpandProperty FullName
}

if (-not (Test-Path $JarPath)) {
    Write-Host "[ERROR] JAR file not found: $JarPath" -ForegroundColor Red
    Write-Host "[TIP] Run build first (repo root): .\gradlew :examples:demo:bootJar" -ForegroundColor Yellow
    exit 1
}

Write-Host "[JAR] $JarPath" -ForegroundColor Green
Write-Host "[Profile] $Profile" -ForegroundColor Green
Write-Host "[Heap] $HeapSize" -ForegroundColor Green
Write-Host "[LogLevel] $LogLevel" -ForegroundColor Green
if ($PackageLogLevel) {
    Write-Host "[PackageLog] $PackageLogLevel" -ForegroundColor Green
}

# Create logs directory
if (-not (Test-Path "logs")) {
    New-Item -ItemType Directory -Path "logs" | Out-Null
}

# JVM options
$JvmArgs = @(
    # Memory settings
    "-Xms$HeapSize",
    "-Xmx$HeapSize",

    # ZGC settings
    "-XX:+UnlockExperimentalVMOptions",
    "-XX:+UseZGC",

    # Encoding
    "-Dfile.encoding=UTF-8",

    # OOM handling
    "-XX:+HeapDumpOnOutOfMemoryError",
    "-XX:HeapDumpPath=logs/heapdump.hprof",
    "-XX:+ExitOnOutOfMemoryError",

    # GC logs
    "-Xlog:gc*:file=logs/gc.log:time,uptime,level,tags:filecount=5,filesize=10m",
    "-Xlog:gc+phases=debug:file=logs/gc-phases.log:time,uptime:filecount=3,filesize=5m",

    # Spring profile
    "-Dspring.profiles.active=$Profile"
)

# Log level settings
$JvmArgs += "-Dlogging.level.root=$LogLevel"

# Package-specific log level (e.g., com.georu=DEBUG)
if ($PackageLogLevel) {
    $parts = $PackageLogLevel -split "="
    if ($parts.Length -eq 2) {
        $JvmArgs += "-Dlogging.level.$($parts[0])=$($parts[1])"
    }
}

# Debug mode
if ($Debug) {
    $JvmArgs += "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005"
    Write-Host "[Debug] Waiting for debugger on port 5005" -ForegroundColor Magenta
}

Write-Host ""
Write-Host "Starting application..." -ForegroundColor Cyan
Write-Host "============================================" -ForegroundColor Cyan

# Execute
$Process = Start-Process -FilePath "java" -ArgumentList ($JvmArgs + @("-jar", $JarPath)) -NoNewWindow -PassThru -Wait

exit $Process.ExitCode

