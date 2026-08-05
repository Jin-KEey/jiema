[CmdletBinding()]
param(
    [switch]$RunMySql,
    [switch]$RunRedis,
    [ValidateNotNullOrEmpty()]
    [string]$JavaHome = 'D:\java1\JDK\JAVA21'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (-not $RunMySql -and -not $RunRedis) {
    throw 'Select at least one isolated capacity gate: -RunMySql or -RunRedis.'
}

$resolvedJavaHome = [System.IO.Path]::GetFullPath($JavaHome)
$javaExecutable = Join-Path $resolvedJavaHome 'bin\java.exe'
if (-not (Test-Path -LiteralPath $javaExecutable -PathType Leaf)) {
    throw 'The configured Java home does not contain bin\java.exe.'
}

if ($RunMySql) {
    foreach ($requiredName in @('DB_URL', 'DB_USERNAME', 'DB_PASSWORD')) {
        $requiredValue = [Environment]::GetEnvironmentVariable($requiredName, 'Process')
        if ([string]::IsNullOrWhiteSpace($requiredValue)) {
            throw "The process environment variable $requiredName is required for the isolated MySQL gate."
        }
    }
}

$scriptRoot = [System.IO.Path]::GetFullPath($PSScriptRoot)
$projectRoot = [System.IO.Path]::GetFullPath((Join-Path $scriptRoot '..\..'))
$mavenWrapper = Join-Path $projectRoot 'mvnw.cmd'
if (-not (Test-Path -LiteralPath $mavenWrapper -PathType Leaf)) {
    throw 'mvnw.cmd was not found at the expected project root.'
}

$previousJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Process')
$previousPath = [Environment]::GetEnvironmentVariable('Path', 'Process')
$previousMySqlGate = [Environment]::GetEnvironmentVariable('RUN_MYSQL_CAPACITY_BASELINE', 'Process')
$previousRedisGate = [Environment]::GetEnvironmentVariable('RUN_REDIS_CAPACITY_BASELINE', 'Process')

try {
    [Environment]::SetEnvironmentVariable('JAVA_HOME', $resolvedJavaHome, 'Process')
    [Environment]::SetEnvironmentVariable(
        'Path',
        ((Join-Path $resolvedJavaHome 'bin') + [System.IO.Path]::PathSeparator + $previousPath),
        'Process')
    [Environment]::SetEnvironmentVariable(
        'RUN_MYSQL_CAPACITY_BASELINE',
        $(if ($RunMySql) { 'true' } else { $null }),
        'Process')
    [Environment]::SetEnvironmentVariable(
        'RUN_REDIS_CAPACITY_BASELINE',
        $(if ($RunRedis) { 'true' } else { $null }),
        'Process')

    $tests = [System.Collections.Generic.List[string]]::new()
    if ($RunMySql) {
        $tests.Add('CapacityBaselineMySqlIntegrationTests')
    }
    if ($RunRedis) {
        $tests.Add('OpenApiRateLimitCapacityRedisIntegrationTests')
        $tests.Add('RiskRateLimitCapacityRedisIntegrationTests')
    }

    Push-Location $projectRoot
    try {
        & $mavenWrapper '-q' ("-Dtest={0}" -f ($tests -join ',')) 'test'
        if ($LASTEXITCODE -ne 0) {
            throw "P7-006 capacity gate failed with Maven exit code $LASTEXITCODE."
        }
    }
    finally {
        Pop-Location
    }
}
finally {
    [Environment]::SetEnvironmentVariable('JAVA_HOME', $previousJavaHome, 'Process')
    [Environment]::SetEnvironmentVariable('Path', $previousPath, 'Process')
    [Environment]::SetEnvironmentVariable('RUN_MYSQL_CAPACITY_BASELINE', $previousMySqlGate, 'Process')
    [Environment]::SetEnvironmentVariable('RUN_REDIS_CAPACITY_BASELINE', $previousRedisGate, 'Process')
}
