$ErrorActionPreference = 'Stop'
$modulePath = Join-Path (Split-Path $PSScriptRoot -Parent) 'ApiStation.DatabaseBackup.psm1'
Import-Module $modulePath -Force
$script:BackupModule = Get-Module ApiStation.DatabaseBackup
$script:OriginalAuthenticationKey = $env:APISTATION_BACKUP_MANIFEST_HMAC_KEY
$env:APISTATION_BACKUP_MANIFEST_HMAC_KEY = [Convert]::ToBase64String(
    [System.Text.Encoding]::UTF8.GetBytes('synthetic-p7-007-hmac-key-32bytes'))

function New-SyntheticBackupPair {
    param(
        [Parameter(Mandatory = $true)][string]$Directory,
        [Parameter(Mandatory = $true)][string]$DumpName,
        [DateTime]$DeleteAfterUtc = [DateTime]::UtcNow.AddHours(1),
        [string]$Payload = 'synthetic-safe-payload'
    )

    $dumpPath = Join-Path $Directory $DumpName
    $manifestPath = $dumpPath + '.manifest.json'
    [System.IO.File]::WriteAllText($dumpPath, $Payload)
    $manifest = [ordered]@{
        formatVersion = 2
        backupFormat = 'mysql-logical-sql'
        createdAtUtc = [DateTime]::UtcNow.AddHours(-2).ToString('o')
        deleteAfterUtc = $DeleteAfterUtc.ToString('o')
        fileName = $DumpName
        bytes = (Get-Item -LiteralPath $dumpPath).Length
        sha256 = (Get-FileHash -LiteralPath $dumpPath -Algorithm SHA256).Hash.ToLowerInvariant()
        schema = [ordered]@{
            migrationVersion = '10'
            successfulMigrations = 10
            businessTableCount = 27
            innoDbTableCount = 27
            columnCount = 100
            indexEntryCount = 80
            foreignKeyCount = 20
            checkConstraintCount = 10
            routineCount = 0
            eventCount = 0
            triggerCount = 0
        }
        authenticationAlgorithm = 'HMAC-SHA256'
    }
    $manifest.authenticationTag = & $script:BackupModule {
        param($candidate)
        New-ApiStationManifestAuthenticationTag $candidate
    } $manifest
    $json = $manifest | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($manifestPath, $json)
    return [pscustomobject]@{
        DumpPath = $dumpPath
        ManifestPath = $manifestPath
        Manifest = $manifest
    }
}

Describe 'ApiStation database backup safety contract' {
    It 'accepts a normal source identifier and rejects option injection' {
        { Assert-ApiStationDatabaseIdentifier 'api_station' } | Should Not Throw
        { Assert-ApiStationDatabaseIdentifier '--all-databases' } | Should Throw
        { Assert-ApiStationDatabaseIdentifier 'api station' } | Should Throw
    }

    It 'only accepts the isolated restore naming convention with exact confirmation' {
        { Assert-ApiStationRestoreTarget 'apistation_restore_0123456789ab' 'apistation_restore_0123456789ab' } |
            Should Not Throw
        { Assert-ApiStationRestoreTarget 'api_station' 'api_station' } | Should Throw
        { Assert-ApiStationRestoreTarget 'apistation_restore_0123456789ab' 'apistation_restore_abcdefabcdef' } |
            Should Throw
    }

    It 'rejects relative, filesystem-root, and workspace backup locations' {
        { Resolve-ApiStationExternalDirectory '.\relative-backup' } | Should Throw
        { Resolve-ApiStationExternalDirectory ([System.IO.Path]::GetPathRoot($PSScriptRoot)) } | Should Throw
        { Resolve-ApiStationExternalDirectory (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) } | Should Throw
    }

    It 'removes only a complete authenticated expired artifact pair' {
        $pair = New-SyntheticBackupPair `
            $TestDrive `
            'apistation-backup-20260804T000000Z-0123456789ab.sql' `
            ([DateTime]::UtcNow.AddHours(-1))
        $resolved = (Get-Item -LiteralPath $TestDrive).FullName.TrimEnd('\', '/')

        (Remove-ExpiredApiStationBackups $TestDrive $resolved -Confirm:$false) | Should Be 1
        (Test-Path -LiteralPath $pair.DumpPath) | Should Be $false
        (Test-Path -LiteralPath $pair.ManifestPath) | Should Be $false
    }

    It 'retains incomplete or forged expired artifact pairs for manual quarantine' {
        $dumpName = 'apistation-backup-20260804T003000Z-1123456789ab.sql'
        $dumpPath = Join-Path $TestDrive $dumpName
        $manifestPath = $dumpPath + '.manifest.json'
        [System.IO.File]::WriteAllText($dumpPath, 'synthetic')
        [System.IO.File]::WriteAllText($manifestPath, (@{
            formatVersion = 2
            fileName = $dumpName
            deleteAfterUtc = [DateTime]::UtcNow.AddHours(-1).ToString('o')
        } | ConvertTo-Json))
        $resolved = (Get-Item -LiteralPath $TestDrive).FullName.TrimEnd('\', '/')

        (Remove-ExpiredApiStationBackups $TestDrive $resolved -Confirm:$false) | Should Be 0
        (Test-Path -LiteralPath $dumpPath) | Should Be $true
        (Test-Path -LiteralPath $manifestPath) | Should Be $true
    }

    It 'accepts an authenticated manifest and rejects modified backup bytes' {
        $pair = New-SyntheticBackupPair `
            $TestDrive `
            'apistation-backup-20260804T010000Z-abcdef012345.sql'

        { Read-ApiStationBackupManifest $pair.DumpPath } | Should Not Throw
        [System.IO.File]::AppendAllText($pair.DumpPath, '-modified')
        { Read-ApiStationBackupManifest $pair.DumpPath } | Should Throw
    }

    It 'rejects a synchronized dump and manifest forgery without the trusted key' {
        $pair = New-SyntheticBackupPair `
            $TestDrive `
            'apistation-backup-20260804T020000Z-bcdef0123456.sql'
        [System.IO.File]::WriteAllText($pair.DumpPath, 'forged-payload')
        $pair.Manifest.bytes = (Get-Item -LiteralPath $pair.DumpPath).Length
        $pair.Manifest.sha256 = (Get-FileHash -LiteralPath $pair.DumpPath -Algorithm SHA256).Hash.ToLowerInvariant()
        [System.IO.File]::WriteAllText(
            $pair.ManifestPath,
            ($pair.Manifest | ConvertTo-Json -Depth 5))

        { Read-ApiStationBackupManifest $pair.DumpPath } | Should Throw
    }

    It 'keeps the verified SQL handle locked against replacement until it is released' {
        $pair = New-SyntheticBackupPair `
            $TestDrive `
            'apistation-backup-20260804T030000Z-cdef01234567.sql'
        $artifact = & $script:BackupModule {
            param($path)
            Open-ApiStationVerifiedBackup $path
        } $pair.DumpPath
        try {
            {
                $replacement = New-Object System.IO.FileStream(
                    $pair.DumpPath,
                    [System.IO.FileMode]::Create,
                    [System.IO.FileAccess]::Write,
                    [System.IO.FileShare]::None)
                $replacement.Dispose()
            } | Should Throw
        }
        finally {
            $artifact.Stream.Dispose()
        }
    }

    It 'requires a separate manifest key and never exposes password command options' {
        $databaseDirectory = Split-Path $PSScriptRoot -Parent
        $wrapperText = Get-ChildItem -LiteralPath $databaseDirectory -File -Filter '*.ps1' |
            ForEach-Object { Get-Content -LiteralPath $_.FullName -Raw }
        ($wrapperText -join "`n") | Should Not Match '(?i)\[string\]\s*\$Password'
        (Get-Content -LiteralPath $modulePath -Raw) | Should Not Match '(?i)--password'

        $oldDatabasePassword = $env:DB_PASSWORD
        try {
            $env:DB_PASSWORD = $env:APISTATION_BACKUP_MANIFEST_HMAC_KEY
            { Read-ApiStationBackupManifest 'D:\synthetic-does-not-exist.sql' } | Should Throw
            & $script:BackupModule { { Get-ApiStationManifestAuthenticationKey } | Should Throw }
        }
        finally {
            $env:DB_PASSWORD = $oldDatabasePassword
        }
    }

    It 'uses transaction-consistent non-dropping dump options and all-object checks' {
        $moduleText = Get-Content -LiteralPath $modulePath -Raw
        $moduleText | Should Match '--single-transaction'
        $moduleText | Should Match '--skip-add-drop-table'
        $moduleText | Should Match '--hex-blob'
        $moduleText | Should Match 'information_schema\.ROUTINES'
        $moduleText | Should Match 'information_schema\.EVENTS'
        $moduleText | Should Match 'information_schema\.TRIGGERS'
    }
}

if ($null -eq $script:OriginalAuthenticationKey) {
    Remove-Item Env:APISTATION_BACKUP_MANIFEST_HMAC_KEY -ErrorAction SilentlyContinue
}
else {
    $env:APISTATION_BACKUP_MANIFEST_HMAC_KEY = $script:OriginalAuthenticationKey
}
