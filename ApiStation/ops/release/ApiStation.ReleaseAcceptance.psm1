Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function New-ApiStationAcceptanceCheck {
    param(
        [Parameter(Mandatory = $true)][string]$Id,
        [Parameter(Mandatory = $true)][bool]$Passed
    )

    return [pscustomobject][ordered]@{
        id = $Id
        status = if ($Passed) { 'PASS' } else { 'FAIL' }
    }
}

function Test-ApiStationContainsAll {
    param(
        [Parameter(Mandatory = $true)][AllowEmptyString()][string]$Text,
        [Parameter(Mandatory = $true)][string[]]$Fragments
    )

    foreach ($fragment in $Fragments) {
        if (-not $Text.Contains($fragment)) {
            return $false
        }
    }
    return $true
}

function Test-ApiStationRequiredFiles {
    param(
        [Parameter(Mandatory = $true)][string]$ProjectDirectory,
        [Parameter(Mandatory = $true)][string[]]$RelativePaths
    )

    foreach ($relativePath in $RelativePaths) {
        if ([System.IO.Path]::IsPathRooted($relativePath) -or $relativePath.Contains('..')) {
            return $false
        }
        $path = Join-Path $ProjectDirectory $relativePath
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
            return $false
        }
    }
    return $true
}

function Test-ApiStationMigrationSequence {
    param([Parameter(Mandatory = $true)][string]$MigrationDirectory)

    if (-not (Test-Path -LiteralPath $MigrationDirectory -PathType Container)) {
        return $false
    }
    $versions = New-Object System.Collections.Generic.List[int]
    foreach ($file in Get-ChildItem -LiteralPath $MigrationDirectory -File) {
        if ($file.Name -eq 'README.md') {
            continue
        }
        if ($file.Name -notmatch '^V(?<version>[1-9][0-9]*)__[A-Za-z0-9_]+\.sql$') {
            return $false
        }
        $versions.Add([int]$Matches.version)
    }
    $actual = @($versions | Sort-Object)
    $expected = @(1..18)
    if ($actual.Count -ne $expected.Count) {
        return $false
    }
    for ($index = 0; $index -lt $expected.Count; $index++) {
        if ($actual[$index] -ne $expected[$index]) {
            return $false
        }
    }
    return $true
}

function Test-ApiStationRepositoryResidue {
    param([Parameter(Mandatory = $true)][string]$ProjectDirectory)

    $forbiddenNames = @('deployment-state.json', 'release.json')
    foreach ($file in Get-ChildItem -LiteralPath $ProjectDirectory -Recurse -File -ErrorAction Stop) {
        if ($forbiddenNames -contains $file.Name.ToLowerInvariant()) {
            return $false
        }
        if ($file.Name -match '^apistation-backup-.*\.(?:sql|manifest\.json)$') {
            return $false
        }
    }
    return $true
}

function Get-ApiStationSourceChecks {
    param([Parameter(Mandatory = $true)][string]$ProjectDirectory)

    $checks = New-Object System.Collections.Generic.List[object]
    $requiredFiles = @(
        'pom.xml',
        'README.md',
        'ARCHITECTURE.md',
        'docs\testing\AUTH_TEST_MATRIX.md',
        'docs\testing\P2_INTEGRATION_TEST_MATRIX.md',
        'docs\testing\P3_MOCK_FLOW_TEST_MATRIX.md',
        'docs\openapi\REGRESSION_MATRIX.md',
        'docs\security\P7-007_SECURITY_CHECKLIST.md',
        'ops\database\Test-ApiStationDatabaseBackup.ps1',
        'ops\deployment\Test-ApiStationDeployment.ps1',
        'ops\performance\Invoke-P7-006CapacityBaseline.ps1',
        'ops\security\Invoke-ApiStationSensitiveDataScan.ps1'
    )
    $checks.Add((New-ApiStationAcceptanceCheck 'PROJECT_EVIDENCE_SET' `
        (Test-ApiStationRequiredFiles $ProjectDirectory $requiredFiles)))

    $pomPath = Join-Path $ProjectDirectory 'pom.xml'
    $pom = if (Test-Path -LiteralPath $pomPath -PathType Leaf) {
        [System.IO.File]::ReadAllText($pomPath)
    }
    else { '' }
    $checks.Add((New-ApiStationAcceptanceCheck 'JAVA_21_BUILD_CONTRACT' `
        (Test-ApiStationContainsAll $pom @('<java.version>21</java.version>', '<finalName>ApiStation</finalName>'))))

    $commonPath = Join-Path $ProjectDirectory 'src\main\resources\application.yml'
    $productionPath = Join-Path $ProjectDirectory 'src\main\resources\application-prod.yml'
    $common = if (Test-Path -LiteralPath $commonPath -PathType Leaf) {
        [System.IO.File]::ReadAllText($commonPath)
    }
    else { '' }
    $production = if (Test-Path -LiteralPath $productionPath -PathType Leaf) {
        [System.IO.File]::ReadAllText($productionPath)
    }
    else { '' }

    $productionConfiguration = Test-ApiStationContainsAll $production @(
        'url: ${DB_URL}',
        'username: ${DB_USERNAME}',
        'password: ${DB_PASSWORD}',
        'host: ${REDIS_HOST}',
        'ddl-auto: validate',
        'baseline-on-migrate: false',
        'enabled: ${OPENAPI_ENABLED:false}',
        'secure: ${SESSION_COOKIE_SECURE:true}',
        'enabled: ${APISTATION_ALERTING_ENABLED:true}',
        'enabled: ${APISTATION_RISK_RATE_LIMIT_ENABLED:true}'
    )
    $checks.Add((New-ApiStationAcceptanceCheck 'PRODUCTION_CONFIGURATION_BOUNDARY' $productionConfiguration))

    $healthAndObservability = Test-ApiStationContainsAll $common @(
        'shutdown: graceful',
        'timeout-per-shutdown-phase: 30s',
        'include: health,info,metrics',
        'show-details: never',
        'show-components: never',
        'probes:',
        'enabled: true',
        'order-funds-anomaly:',
        'batch-job-failure:'
    )
    $checks.Add((New-ApiStationAcceptanceCheck 'HEALTH_METRICS_ALERTING_CONFIGURATION' $healthAndObservability))

    $migrationDirectory = Join-Path $ProjectDirectory 'src\main\resources\db\migration'
    $checks.Add((New-ApiStationAcceptanceCheck 'FLYWAY_V1_V18_SEQUENCE' `
        (Test-ApiStationMigrationSequence $migrationDirectory)))

    $functionalTests = @(
        'src\test\java\com\apistation\auth\SecurityAuthorizationIntegrationTests.java',
        'src\test\java\com\apistation\integration\ProductWalletOrderIntegrationTests.java',
        'src\test\java\com\apistation\order\OrderFundsIntegrationTests.java',
        'src\test\java\com\apistation\order\OrderTimeoutJobTests.java',
        'src\test\java\com\apistation\provider\SmsOrderFlowJobTests.java',
        'src\test\java\com\apistation\openapi\OpenApiTrafficControlIntegrationTests.java',
        'src\test\java\com\apistation\risk\RiskRuntimeWebIntegrationTests.java'
    )
    $checks.Add((New-ApiStationAcceptanceCheck 'FUNCTION_AUTHORIZATION_FUNDS_TESTS' `
        (Test-ApiStationRequiredFiles $ProjectDirectory $functionalTests)))

    $operationalTests = @(
        'src\test\java\com\apistation\observability\ActuatorEndpointTests.java',
        'src\test\java\com\apistation\observability\AlertingIntegrationTests.java',
        'src\test\java\com\apistation\observability\DependencyHealthIntegrationTests.java',
        'src\test\java\com\apistation\database\DatabaseBackupSafetyContractTests.java',
        'src\test\java\com\apistation\database\DatabaseBackupRestoreDrillMySqlIntegrationTests.java',
        'src\test\java\com\apistation\deployment\DeploymentSafetyContractTests.java',
        'src\test\java\com\apistation\security\SensitiveDataScanContractTests.java',
        'src\test\java\com\apistation\performance\CapacityBaselineMySqlIntegrationTests.java'
    )
    $checks.Add((New-ApiStationAcceptanceCheck 'OPERATIONS_SAFETY_TESTS' `
        (Test-ApiStationRequiredFiles $ProjectDirectory $operationalTests)))
    $checks.Add((New-ApiStationAcceptanceCheck 'NO_BACKUP_OR_DEPLOYMENT_RESIDUE' `
        (Test-ApiStationRepositoryResidue $ProjectDirectory)))
    return $checks | ForEach-Object { $_ }
}

function Get-ApiStationSurefireSummary {
    param([Parameter(Mandatory = $true)][string]$ReportDirectory)

    if (-not (Test-Path -LiteralPath $ReportDirectory -PathType Container)) {
        return $null
    }
    $files = @(Get-ChildItem -LiteralPath $ReportDirectory -Filter 'TEST-*.xml' -File)
    if ($files.Count -eq 0) {
        return $null
    }
    $tests = 0
    $failures = 0
    $errors = 0
    $skipped = 0
    $suiteNames = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::Ordinal)
    foreach ($file in $files) {
        [xml]$document = [System.IO.File]::ReadAllText($file.FullName)
        $suite = $document.testsuite
        if ($null -eq $suite) {
            return $null
        }
        $tests += [int]$suite.tests
        $failures += [int]$suite.failures
        $errors += [int]$suite.errors
        $skipped += [int]$suite.skipped
        [void]$suiteNames.Add([string]$suite.name)
    }
    $requiredSuites = @(
        'com.apistation.ApiStationApplicationTests',
        'com.apistation.auth.SecurityAuthorizationIntegrationTests',
        'com.apistation.integration.ProductWalletOrderIntegrationTests',
        'com.apistation.observability.ActuatorEndpointTests',
        'com.apistation.observability.AlertingIntegrationTests',
        'com.apistation.database.DatabaseBackupSafetyContractTests',
        'com.apistation.deployment.DeploymentSafetyContractTests',
        'com.apistation.security.SensitiveDataScanContractTests'
    )
    $requiredSuitesPresent = $true
    foreach ($requiredSuite in $requiredSuites) {
        if (-not $suiteNames.Contains($requiredSuite)) {
            $requiredSuitesPresent = $false
            break
        }
    }
    return [pscustomobject][ordered]@{
        tests = $tests
        passed = $tests - $failures - $errors - $skipped
        skipped = $skipped
        failures = $failures
        errors = $errors
        requiredSuitesPresent = $requiredSuitesPresent
    }
}

function Get-ApiStationJarEvidence {
    param([Parameter(Mandatory = $true)][string]$JarPath)

    if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) {
        return $null
    }
    $file = Get-Item -LiteralPath $JarPath
    if ($file.Length -le 0) {
        return $null
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($file.FullName)
    try {
        $entries = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::Ordinal)
        foreach ($entry in $archive.Entries) {
            [void]$entries.Add($entry.FullName.Replace('\', '/'))
        }
        $requiredEntries = @(
            'META-INF/MANIFEST.MF',
            'BOOT-INF/classes/com/apistation/ApiStationApplication.class',
            'BOOT-INF/classes/application.yml',
            'BOOT-INF/classes/application-prod.yml'
        )
        foreach ($version in 1..18) {
            $prefix = "BOOT-INF/classes/db/migration/V${version}__"
            if (-not ($entries | Where-Object { $_.StartsWith($prefix, [System.StringComparison]::Ordinal) })) {
                return $null
            }
        }
        foreach ($requiredEntry in $requiredEntries) {
            if (-not $entries.Contains($requiredEntry)) {
                return $null
            }
        }
    }
    finally {
        $archive.Dispose()
    }
    return [pscustomobject][ordered]@{
        fileName = 'ApiStation.jar'
        bytes = [long]$file.Length
        sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    }
}

function Invoke-ApiStationSecurityScan {
    param([Parameter(Mandatory = $true)][string]$ProjectDirectory)

    $scanner = Join-Path $ProjectDirectory 'ops\security\Invoke-ApiStationSensitiveDataScan.ps1'
    if (-not (Test-Path -LiteralPath $scanner -PathType Leaf)) {
        return $false
    }
    $process = Start-Process `
        -FilePath 'powershell.exe' `
        -ArgumentList @(
            '-NoProfile',
            '-NonInteractive',
            '-ExecutionPolicy',
            'Bypass',
            '-File',
            $scanner,
            '-ProjectDirectory',
            $ProjectDirectory
        ) `
        -WindowStyle Hidden `
        -Wait `
        -PassThru
    return $process.ExitCode -eq 0
}

function Invoke-ApiStationReleaseAcceptance {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$ProjectDirectory,
        [ValidateSet('Source', 'Final')][string]$Mode = 'Source'
    )

    $project = [System.IO.Path]::GetFullPath($ProjectDirectory).TrimEnd('\', '/')
    if (-not (Test-Path -LiteralPath $project -PathType Container)) {
        throw 'Release acceptance project directory does not exist.'
    }
    $checks = New-Object System.Collections.Generic.List[object]
    foreach ($check in Get-ApiStationSourceChecks $project) {
        $checks.Add($check)
    }

    $artifact = $null
    $tests = $null
    if ($Mode -eq 'Final') {
        $artifact = Get-ApiStationJarEvidence (Join-Path $project 'target\ApiStation.jar')
        $checks.Add((New-ApiStationAcceptanceCheck 'FINAL_EXECUTABLE_JAR' ($null -ne $artifact)))
        $tests = Get-ApiStationSurefireSummary (Join-Path $project 'target\surefire-reports')
        $testsPassed = $null -ne $tests -and
            $tests.tests -gt 0 -and
            $tests.failures -eq 0 -and
            $tests.errors -eq 0 -and
            $tests.requiredSuitesPresent
        $checks.Add((New-ApiStationAcceptanceCheck 'FINAL_MAVEN_TEST_REPORTS' $testsPassed))
        $checks.Add((New-ApiStationAcceptanceCheck 'FINAL_SENSITIVE_DATA_SCAN' `
            (Invoke-ApiStationSecurityScan $project)))
    }

    $failed = @($checks | Where-Object { $_.status -eq 'FAIL' })
    $softwareStatus = if ($failed.Count -eq 0) { 'ACCEPTED' } else { 'REJECTED' }
    $externalPrerequisites = @(
        [pscustomobject][ordered]@{ id = 'TLS_EDGE_AND_TRUSTED_PROXY'; status = 'OPEN' },
        [pscustomobject][ordered]@{ id = 'PRODUCTION_SECRET_MANAGEMENT'; status = 'OPEN' },
        [pscustomobject][ordered]@{ id = 'PRODUCTION_DATASTORE_ACCOUNTS'; status = 'OPEN' },
        [pscustomobject][ordered]@{ id = 'SESSION_AND_ROUTING_TOPOLOGY'; status = 'OPEN' },
        [pscustomobject][ordered]@{ id = 'CENTRAL_ALERT_AND_LOG_SINK'; status = 'OPEN' },
        [pscustomobject][ordered]@{ id = 'ARTIFACT_ATTESTATION_AND_IMMUTABILITY'; status = 'OPEN' },
        [pscustomobject][ordered]@{ id = 'REAL_PROVIDER_INITIAL_CONFIGURATION'; status = 'DEFERRED' }
    )
    return [pscustomobject][ordered]@{
        schemaVersion = 1
        generatedAtUtc = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH:mm:ssZ')
        mode = $Mode.ToUpperInvariant()
        softwareReleaseCandidate = $softwareStatus
        productionCutover = 'NOT_AUTHORIZED'
        checks = @($checks | ForEach-Object { $_ })
        artifact = $artifact
        tests = $tests
        externalPrerequisites = $externalPrerequisites
    }
}

Export-ModuleMember -Function Invoke-ApiStationReleaseAcceptance
