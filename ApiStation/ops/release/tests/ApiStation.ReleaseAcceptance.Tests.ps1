$ErrorActionPreference = 'Stop'
$modulePath = Join-Path (Split-Path $PSScriptRoot -Parent) 'ApiStation.ReleaseAcceptance.psm1'
Import-Module $modulePath -Force -DisableNameChecking
$script:ReleaseModule = Get-Module ApiStation.ReleaseAcceptance

Describe 'ApiStation release acceptance contract' {
    It 'accepts the checked-in source evidence without authorizing production cutover' {
        $project = Split-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) -Parent
        $report = Invoke-ApiStationReleaseAcceptance -ProjectDirectory $project -Mode Source

        $report.softwareReleaseCandidate | Should Be 'ACCEPTED'
        $report.productionCutover | Should Be 'NOT_AUTHORIZED'
        @($report.checks | Where-Object { $_.status -eq 'FAIL' }).Count | Should Be 0
        @($report.externalPrerequisites | Where-Object { $_.status -eq 'OPEN' }).Count | Should BeGreaterThan 0
    }

    It 'keeps the report on a fixed whitelist without paths or runtime identifiers' {
        $project = Split-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) -Parent
        $report = Invoke-ApiStationReleaseAcceptance -ProjectDirectory $project -Mode Source
        $report.PSObject.Properties.Name | Should Be @(
            'schemaVersion',
            'generatedAtUtc',
            'mode',
            'softwareReleaseCandidate',
            'productionCutover',
            'checks',
            'artifact',
            'tests',
            'externalPrerequisites'
        )
        $json = $report | ConvertTo-Json -Depth 8
        $json.Contains($project) | Should Be $false
        $json | Should Not Match '(?i)requestId|clientId|userId|order(?:No|Id)|transaction|phone|sms|nonce|exception|actualPath'
    }

    It 'requires exactly one continuous Flyway V1 through V18 sequence' {
        $migrationDirectory = Join-Path $TestDrive 'migration'
        New-Item -ItemType Directory -Path $migrationDirectory | Out-Null
        foreach ($version in 1..11) {
            New-Item -ItemType File -Path (Join-Path $migrationDirectory "V${version}__synthetic.sql") | Out-Null
        }
        (& $script:ReleaseModule {
                param($directory)
                Test-ApiStationMigrationSequence $directory
            } $migrationDirectory) | Should Be $false

        foreach ($version in 12..18) { New-Item -ItemType File -Path (Join-Path $migrationDirectory "V${version}__synthetic.sql") | Out-Null }
        (& $script:ReleaseModule {
                param($directory)
                Test-ApiStationMigrationSequence $directory
            } $migrationDirectory) | Should Be $true

        New-Item -ItemType File -Path (Join-Path $migrationDirectory 'V18__duplicate.sql') | Out-Null
        (& $script:ReleaseModule {
                param($directory)
                Test-ApiStationMigrationSequence $directory
            } $migrationDirectory) | Should Be $false
    }

    It 'rejects backup or deployment state residue inside a project tree' {
        $project = Join-Path $TestDrive 'project'
        New-Item -ItemType Directory -Path $project | Out-Null
        (& $script:ReleaseModule {
                param($directory)
                Test-ApiStationRepositoryResidue $directory
            } $project) | Should Be $true

        New-Item -ItemType File -Path (Join-Path $project 'deployment-state.json') | Out-Null
        (& $script:ReleaseModule {
                param($directory)
                Test-ApiStationRepositoryResidue $directory
            } $project) | Should Be $false
    }

    It 'returns a nonzero process result and a rejected report for incomplete source' {
        $project = Join-Path $TestDrive 'incomplete-project'
        New-Item -ItemType Directory -Path $project | Out-Null
        $entryPoint = Join-Path (Split-Path $PSScriptRoot -Parent) 'Invoke-ApiStationReleaseAcceptance.ps1'
        $process = Start-Process `
            -FilePath 'powershell.exe' `
            -ArgumentList @(
                '-NoProfile',
                '-NonInteractive',
                '-ExecutionPolicy',
                'Bypass',
                '-File',
                $entryPoint,
                '-ProjectDirectory',
                $project,
                '-Mode',
                'Source'
            ) `
            -WindowStyle Hidden `
            -Wait `
            -PassThru

        $process.ExitCode | Should Not Be 0
        $reportPath = Join-Path $project 'target\release-acceptance\release-acceptance.json'
        (Test-Path -LiteralPath $reportPath -PathType Leaf) | Should Be $true
        $report = Get-Content -LiteralPath $reportPath -Raw | ConvertFrom-Json
        $report.softwareReleaseCandidate | Should Be 'REJECTED'
        $report.productionCutover | Should Be 'NOT_AUTHORIZED'
    }

    It 'validates packaged application and migration entries before hashing an artifact' {
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $content = Join-Path $TestDrive 'jar-content'
        $paths = @(
            'META-INF\MANIFEST.MF',
            'BOOT-INF\classes\com\apistation\ApiStationApplication.class',
            'BOOT-INF\classes\application.yml',
            'BOOT-INF\classes\application-prod.yml'
        )
        foreach ($version in 1..18) {
            $paths += "BOOT-INF\classes\db\migration\V${version}__synthetic.sql"
        }
        foreach ($relativePath in $paths) {
            $path = Join-Path $content $relativePath
            New-Item -ItemType Directory -Path (Split-Path $path -Parent) -Force | Out-Null
            [System.IO.File]::WriteAllText($path, 'synthetic')
        }
        $jar = Join-Path $TestDrive 'ApiStation.jar'
        [System.IO.Compression.ZipFile]::CreateFromDirectory($content, $jar)
        $evidence = & $script:ReleaseModule {
            param($path)
            Get-ApiStationJarEvidence $path
        } $jar

        $evidence.fileName | Should Be 'ApiStation.jar'
        $evidence.bytes | Should BeGreaterThan 0
        $evidence.sha256 | Should Match '^[0-9a-f]{64}$'
    }

    It 'aggregates only successful Surefire evidence with required suites present' {
        $reports = Join-Path $TestDrive 'surefire-reports'
        New-Item -ItemType Directory -Path $reports | Out-Null
        $required = @(
            'com.apistation.ApiStationApplicationTests',
            'com.apistation.auth.SecurityAuthorizationIntegrationTests',
            'com.apistation.integration.ProductWalletOrderIntegrationTests',
            'com.apistation.observability.ActuatorEndpointTests',
            'com.apistation.observability.AlertingIntegrationTests',
            'com.apistation.database.DatabaseBackupSafetyContractTests',
            'com.apistation.deployment.DeploymentSafetyContractTests',
            'com.apistation.security.SensitiveDataScanContractTests'
        )
        $index = 0
        foreach ($suite in $required) {
            $index++
            $xml = '<testsuite name="' + $suite + '" tests="1" failures="0" errors="0" skipped="0"></testsuite>'
            [System.IO.File]::WriteAllText((Join-Path $reports "TEST-${index}.xml"), $xml)
        }
        $summary = & $script:ReleaseModule {
            param($directory)
            Get-ApiStationSurefireSummary $directory
        } $reports

        $summary.tests | Should Be 8
        $summary.passed | Should Be 8
        $summary.requiredSuitesPresent | Should Be $true
        $summary.failures | Should Be 0
        $summary.errors | Should Be 0
    }
}
