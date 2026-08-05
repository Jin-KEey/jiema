Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:ProjectRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$script:BackupNamePattern = '^apistation-backup-\d{8}T\d{6}Z-[a-f0-9]{12}\.sql$'
$script:RestoreTargetPattern = '^apistation_restore_[a-f0-9]{12}$'
$script:ManifestSchemaProperties = @(
    'migrationVersion',
    'successfulMigrations',
    'businessTableCount',
    'innoDbTableCount',
    'columnCount',
    'indexEntryCount',
    'foreignKeyCount',
    'checkConstraintCount',
    'routineCount',
    'eventCount',
    'triggerCount'
)

function Assert-ApiStationDatabaseIdentifier {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)]
        [string]$Database
    )

    if ($Database -notmatch '^[A-Za-z][A-Za-z0-9_]{0,63}$') {
        throw 'Database name must be a 1-64 character MySQL identifier containing only letters, digits, and underscores.'
    }
}

function Assert-ApiStationRestoreTarget {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)]
        [string]$Database,

        [Parameter(Mandatory = $true)]
        [string]$Confirmation
    )

    if ($Database -notmatch $script:RestoreTargetPattern) {
        throw 'Restore target must use the isolated apistation_restore_<12 lowercase hex> naming convention.'
    }
    if ($Confirmation -cne $Database) {
        throw 'Restore target confirmation must exactly match the target database name.'
    }
}

function Resolve-ApiStationExternalDirectory {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path,

        [switch]$Create
    )

    if (-not [System.IO.Path]::IsPathRooted($Path)) {
        throw 'Backup directories must be absolute paths.'
    }

    $absolute = [System.IO.Path]::GetFullPath($Path).TrimEnd('\', '/')
    $volumeRoot = [System.IO.Path]::GetPathRoot($absolute).TrimEnd('\', '/')
    if ($absolute -eq $volumeRoot) {
        throw 'A filesystem root cannot be used as a backup directory.'
    }

    $projectPrefix = $script:ProjectRoot.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    if ($absolute -eq $script:ProjectRoot -or $absolute.StartsWith($projectPrefix, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'Backup artifacts must be stored outside the project workspace.'
    }

    if (-not (Test-Path -LiteralPath $absolute -PathType Container)) {
        if (-not $Create) {
            throw 'Backup directory does not exist.'
        }
        [void](New-Item -ItemType Directory -Path $absolute)
    }

    return (Get-Item -LiteralPath $absolute).FullName.TrimEnd('\', '/')
}

function Get-ApiStationMySqlSettings {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)]
        [string]$Server,

        [ValidateRange(1, 65535)]
        [int]$Port,

        [Parameter(Mandatory = $true)]
        [string]$Username,

        [Parameter(Mandatory = $true)]
        [string]$MySqlBinDirectory
    )

    if ($Server -notmatch '^[A-Za-z0-9.-]+$') {
        throw 'Database server must be a hostname or IPv4 address without whitespace or options.'
    }
    if ($Username -notmatch '^[A-Za-z0-9_.@$-]+$') {
        throw 'Database username contains unsupported characters.'
    }
    if ([string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        throw 'DB_PASSWORD must be injected into the current process environment.'
    }
    if (-not [System.IO.Path]::IsPathRooted($MySqlBinDirectory)) {
        throw 'MySQL bin directory must be an absolute path.'
    }

    $bin = [System.IO.Path]::GetFullPath($MySqlBinDirectory)
    $mysql = Join-Path $bin 'mysql.exe'
    $dump = Join-Path $bin 'mysqldump.exe'
    if (-not (Test-Path -LiteralPath $mysql -PathType Leaf)) {
        throw 'mysql.exe was not found in the configured MySQL bin directory.'
    }
    if (-not (Test-Path -LiteralPath $dump -PathType Leaf)) {
        throw 'mysqldump.exe was not found in the configured MySQL bin directory.'
    }

    return [pscustomobject]@{
        Server = $Server
        Port = $Port
        Username = $Username
        Password = $env:DB_PASSWORD
        MySql = $mysql
        MySqlDump = $dump
    }
}

function ConvertTo-ApiStationNativeArgument {
    param([Parameter(Mandatory = $true)][string]$Value)

    if ($Value.Contains('"') -or $Value.Contains("`r") -or $Value.Contains("`n")) {
        throw 'Native process arguments cannot contain quotes or line breaks.'
    }
    if ($Value -match '\s') {
        return '"' + $Value + '"'
    }
    return $Value
}

function Get-ApiStationManifestAuthenticationKey {
    $encoded = $env:APISTATION_BACKUP_MANIFEST_HMAC_KEY
    if ([string]::IsNullOrWhiteSpace($encoded)) {
        throw 'APISTATION_BACKUP_MANIFEST_HMAC_KEY must be injected into the current process environment.'
    }
    if (-not [string]::IsNullOrEmpty($env:DB_PASSWORD) -and $encoded -ceq $env:DB_PASSWORD) {
        throw 'The backup manifest authentication key must not reuse DB_PASSWORD.'
    }
    try {
        $key = [Convert]::FromBase64String($encoded)
    }
    catch {
        throw 'The backup manifest authentication key must be valid Base64.'
    }
    if ($key.Length -lt 32) {
        [Array]::Clear($key, 0, $key.Length)
        throw 'The backup manifest authentication key must contain at least 32 bytes.'
    }
    if (-not [string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        $passwordBytes = [System.Text.Encoding]::UTF8.GetBytes($env:DB_PASSWORD)
        try {
            if ($passwordBytes.Length -eq $key.Length) {
                $difference = 0
                for ($index = 0; $index -lt $key.Length; $index++) {
                    $difference = $difference -bor ($key[$index] -bxor $passwordBytes[$index])
                }
                if ($difference -eq 0) {
                    [Array]::Clear($key, 0, $key.Length)
                    throw 'The backup manifest authentication key must not reuse DB_PASSWORD.'
                }
            }
        }
        finally {
            [Array]::Clear($passwordBytes, 0, $passwordBytes.Length)
        }
    }
    return ,$key
}

function Get-ApiStationManifestCanonicalBytes {
    param([Parameter(Mandatory = $true)]$Manifest)

    $values = @(
        [string]$Manifest.formatVersion,
        [string]$Manifest.backupFormat,
        [string]$Manifest.createdAtUtc,
        [string]$Manifest.deleteAfterUtc,
        [string]$Manifest.fileName,
        [string]$Manifest.bytes,
        [string]$Manifest.sha256,
        [string]$Manifest.authenticationAlgorithm
    )
    foreach ($property in $script:ManifestSchemaProperties) {
        $values += [string]$Manifest.schema.$property
    }

    $builder = New-Object System.Text.StringBuilder
    foreach ($value in $values) {
        $valueBytes = [System.Text.Encoding]::UTF8.GetBytes($value)
        [void]$builder.Append($valueBytes.Length)
        [void]$builder.Append(':')
        [void]$builder.Append($value)
        [void]$builder.Append("`n")
    }
    return ,[System.Text.Encoding]::UTF8.GetBytes($builder.ToString())
}

function New-ApiStationManifestAuthenticationTag {
    param([Parameter(Mandatory = $true)]$Manifest)

    $key = Get-ApiStationManifestAuthenticationKey
    $canonical = Get-ApiStationManifestCanonicalBytes $Manifest
    $hmac = $null
    try {
        $hmac = New-Object System.Security.Cryptography.HMACSHA256 -ArgumentList (,$key)
        $tag = $hmac.ComputeHash($canonical)
        try {
            return (($tag | ForEach-Object { $_.ToString('x2') }) -join '')
        }
        finally {
            [Array]::Clear($tag, 0, $tag.Length)
        }
    }
    finally {
        if ($null -ne $hmac) {
            $hmac.Dispose()
        }
        [Array]::Clear($canonical, 0, $canonical.Length)
        [Array]::Clear($key, 0, $key.Length)
    }
}

function Test-ApiStationConstantTimeTextEquals {
    param(
        [Parameter(Mandatory = $true)][string]$Left,
        [Parameter(Mandatory = $true)][string]$Right
    )

    if ($Left.Length -ne $Right.Length) {
        return $false
    }
    $difference = 0
    for ($index = 0; $index -lt $Left.Length; $index++) {
        $difference = $difference -bor ([int]$Left[$index] -bxor [int]$Right[$index])
    }
    return $difference -eq 0
}

function Assert-ApiStationBackupManifest {
    param(
        [Parameter(Mandatory = $true)]$Manifest,
        [Parameter(Mandatory = $true)][string]$ExpectedFileName,
        [switch]$AllowExpired
    )

    try {
        if ($Manifest.formatVersion -ne 2 -or $Manifest.backupFormat -cne 'mysql-logical-sql') {
            throw 'invalid'
        }
        if ($Manifest.fileName -cne $ExpectedFileName -or $Manifest.fileName -notmatch $script:BackupNamePattern) {
            throw 'invalid'
        }
        if ($Manifest.sha256 -notmatch '^[a-f0-9]{64}$' -or [long]$Manifest.bytes -le 0) {
            throw 'invalid'
        }
        if ($Manifest.authenticationAlgorithm -cne 'HMAC-SHA256' -or
                $Manifest.authenticationTag -notmatch '^[a-f0-9]{64}$') {
            throw 'invalid'
        }
        if ($null -eq $Manifest.schema -or [string]::IsNullOrWhiteSpace([string]$Manifest.schema.migrationVersion)) {
            throw 'invalid'
        }
        foreach ($property in $script:ManifestSchemaProperties | Where-Object { $_ -ne 'migrationVersion' }) {
            if ([long]$Manifest.schema.$property -lt 0) {
                throw 'invalid'
            }
        }
        $createdAt = [DateTime]::Parse(
            [string]$Manifest.createdAtUtc,
            [System.Globalization.CultureInfo]::InvariantCulture,
            [System.Globalization.DateTimeStyles]::RoundtripKind)
        $deleteAfter = [DateTime]::Parse(
            [string]$Manifest.deleteAfterUtc,
            [System.Globalization.CultureInfo]::InvariantCulture,
            [System.Globalization.DateTimeStyles]::RoundtripKind)
        if ($deleteAfter.ToUniversalTime() -le $createdAt.ToUniversalTime()) {
            throw 'invalid'
        }
        $expectedTag = New-ApiStationManifestAuthenticationTag $Manifest
        if (-not (Test-ApiStationConstantTimeTextEquals $expectedTag ([string]$Manifest.authenticationTag))) {
            throw 'authentication'
        }
        if (-not $AllowExpired -and $deleteAfter.ToUniversalTime() -le [DateTime]::UtcNow) {
            throw 'expired'
        }
        return $deleteAfter.ToUniversalTime()
    }
    catch {
        if ($_.Exception.Message -eq 'expired') {
            throw 'Backup retention deadline has passed; the artifact must not be restored.'
        }
        if ($_.Exception.Message -eq 'authentication') {
            throw 'Backup manifest authentication verification failed.'
        }
        throw 'Backup manifest format is unsupported or incomplete.'
    }
}

function New-ApiStationProcessStartInfo {
    param(
        [Parameter(Mandatory = $true)][string]$FileName,
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [Parameter(Mandatory = $true)][string]$Password
    )

    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $FileName
    $startInfo.Arguments = (($Arguments | ForEach-Object { ConvertTo-ApiStationNativeArgument $_ }) -join ' ')
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.EnvironmentVariables['MYSQL_PWD'] = $Password
    return $startInfo
}

function Invoke-ApiStationMySqlQuery {
    param(
        [Parameter(Mandatory = $true)]$Settings,
        [Parameter(Mandatory = $true)][string]$Sql,
        [string]$Database
    )

    $arguments = @(
        '--protocol=TCP',
        "--host=$($Settings.Server)",
        "--port=$($Settings.Port)",
        "--user=$($Settings.Username)",
        '--default-character-set=utf8mb4',
        '--batch',
        '--skip-column-names'
    )
    if (-not [string]::IsNullOrWhiteSpace($Database)) {
        Assert-ApiStationDatabaseIdentifier $Database
        $arguments += "--database=$Database"
    }
    $arguments += "--execute=$Sql"

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = New-ApiStationProcessStartInfo $Settings.MySql $arguments $Settings.Password
    try {
        if (-not $process.Start()) {
            throw 'mysql.exe could not be started.'
        }
        $outputTask = $process.StandardOutput.ReadToEndAsync()
        $errorTask = $process.StandardError.ReadToEndAsync()
        $process.WaitForExit()
        $output = $outputTask.GetAwaiter().GetResult()
        [void]$errorTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            throw "MySQL query failed with exit code $($process.ExitCode); diagnostic output was suppressed."
        }
        return $output.Trim()
    }
    finally {
        $process.Dispose()
    }
}

function Get-ApiStationSchemaFacts {
    param(
        [Parameter(Mandatory = $true)]$Settings,
        [Parameter(Mandatory = $true)][string]$Database
    )

    Assert-ApiStationDatabaseIdentifier $Database
    $quoted = "'$Database'"
    $historyExists = Invoke-ApiStationMySqlQuery $Settings "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=$quoted AND TABLE_NAME='flyway_schema_history'" 
    if ($historyExists -ne '1') {
        throw 'The database does not contain Flyway schema history.'
    }

    $migrationVersion = Invoke-ApiStationMySqlQuery $Settings 'SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1' $Database
    $sql = "SELECT CONCAT_WS('|'," +
        "(SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=$quoted AND TABLE_TYPE='BASE TABLE' AND TABLE_NAME<>'flyway_schema_history')," +
        "(SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=$quoted AND TABLE_TYPE='BASE TABLE' AND TABLE_NAME<>'flyway_schema_history' AND ENGINE='InnoDB')," +
        "(SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=$quoted AND TABLE_NAME<>'flyway_schema_history')," +
        "(SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=$quoted AND TABLE_NAME<>'flyway_schema_history')," +
        "(SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=$quoted)," +
        "(SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=$quoted AND CONSTRAINT_TYPE='CHECK')," +
        "(SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=$quoted)," +
        "(SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA=$quoted)," +
        "(SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=$quoted)," +
        "(SELECT COUNT(*) FROM flyway_schema_history WHERE success=1))"
    $values = (Invoke-ApiStationMySqlQuery $Settings $sql $Database) -split '\|'
    if ($values.Count -ne 10) {
        throw 'Database schema facts could not be read.'
    }

    return [ordered]@{
        migrationVersion = $migrationVersion
        successfulMigrations = [int]$values[9]
        businessTableCount = [int]$values[0]
        innoDbTableCount = [int]$values[1]
        columnCount = [int]$values[2]
        indexEntryCount = [int]$values[3]
        foreignKeyCount = [int]$values[4]
        checkConstraintCount = [int]$values[5]
        routineCount = [int]$values[6]
        eventCount = [int]$values[7]
        triggerCount = [int]$values[8]
    }
}

function Protect-ApiStationBackupFile {
    param([Parameter(Mandatory = $true)][string]$Path)

    try {
        $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
        $acl = Get-Acl -LiteralPath $Path
        $acl.SetAccessRuleProtection($true, $false)
        $rule = New-Object System.Security.AccessControl.FileSystemAccessRule(
            $identity,
            [System.Security.AccessControl.FileSystemRights]::FullControl,
            [System.Security.AccessControl.AccessControlType]::Allow)
        $acl.SetAccessRule($rule)
        Set-Acl -LiteralPath $Path -AclObject $acl
    }
    catch {
        throw 'The backup artifact could not be restricted to the current Windows identity.'
    }
}

function New-ApiStationDatabaseBackup {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$Database,
        [Parameter(Mandatory = $true)][string]$DestinationDirectory,
        [Parameter(Mandatory = $true)][string]$Server,
        [ValidateRange(1, 65535)][int]$Port = 3306,
        [Parameter(Mandatory = $true)][string]$Username,
        [Parameter(Mandatory = $true)][string]$MySqlBinDirectory,
        [ValidateRange(1, 744)][int]$RetentionHours = 24
    )

    Assert-ApiStationDatabaseIdentifier $Database
    $destination = Resolve-ApiStationExternalDirectory $DestinationDirectory -Create
    $settings = Get-ApiStationMySqlSettings $Server $Port $Username $MySqlBinDirectory
    $authenticationKey = Get-ApiStationManifestAuthenticationKey
    [Array]::Clear($authenticationKey, 0, $authenticationKey.Length)
    $facts = Get-ApiStationSchemaFacts $settings $Database
    if ($facts.businessTableCount -lt 1 -or $facts.businessTableCount -ne $facts.innoDbTableCount) {
        throw 'Backup requires a migrated schema whose business tables all use InnoDB.'
    }

    $createdAt = [DateTime]::UtcNow
    $stamp = $createdAt.ToString('yyyyMMddTHHmmssZ')
    $id = [Guid]::NewGuid().ToString('N').Substring(0, 12)
    $fileName = "apistation-backup-$stamp-$id.sql"
    $backupPath = Join-Path $destination $fileName
    $partialPath = $backupPath + '.partial'
    $manifestPath = $backupPath + '.manifest.json'
    if ((Test-Path -LiteralPath $backupPath) -or (Test-Path -LiteralPath $partialPath) -or (Test-Path -LiteralPath $manifestPath)) {
        throw 'A generated backup artifact already exists; no file was overwritten.'
    }

    $arguments = @(
        '--protocol=TCP',
        "--host=$($settings.Server)",
        "--port=$($settings.Port)",
        "--user=$($settings.Username)",
        '--default-character-set=utf8mb4',
        '--single-transaction',
        '--quick',
        '--skip-lock-tables',
        '--skip-add-locks',
        '--skip-add-drop-table',
        '--hex-blob',
        '--routines',
        '--events',
        '--triggers',
        '--set-gtid-purged=OFF',
        '--no-tablespaces',
        '--column-statistics=0',
        $Database
    )

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = New-ApiStationProcessStartInfo $settings.MySqlDump $arguments $settings.Password
    $fileStream = $null
    try {
        $fileStream = New-Object System.IO.FileStream(
            $partialPath,
            [System.IO.FileMode]::CreateNew,
            [System.IO.FileAccess]::Write,
            [System.IO.FileShare]::None)
        if (-not $process.Start()) {
            throw 'mysqldump.exe could not be started.'
        }
        $copyTask = $process.StandardOutput.BaseStream.CopyToAsync($fileStream)
        $errorTask = $process.StandardError.ReadToEndAsync()
        [void]$copyTask.GetAwaiter().GetResult()
        $fileStream.Flush($true)
        $fileStream.Dispose()
        $fileStream = $null
        $process.WaitForExit()
        [void]$errorTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            throw "mysqldump failed with exit code $($process.ExitCode); diagnostic output was suppressed."
        }
        if ((Get-Item -LiteralPath $partialPath).Length -le 0) {
            throw 'mysqldump produced an empty artifact.'
        }

        Move-Item -LiteralPath $partialPath -Destination $backupPath
        Protect-ApiStationBackupFile $backupPath
        $sha256 = (Get-FileHash -LiteralPath $backupPath -Algorithm SHA256).Hash.ToLowerInvariant()
        $manifest = [ordered]@{
            formatVersion = 2
            backupFormat = 'mysql-logical-sql'
            createdAtUtc = $createdAt.ToString('o')
            deleteAfterUtc = $createdAt.AddHours($RetentionHours).ToString('o')
            fileName = $fileName
            bytes = (Get-Item -LiteralPath $backupPath).Length
            sha256 = $sha256
            schema = $facts
            authenticationAlgorithm = 'HMAC-SHA256'
        }
        $manifest.authenticationTag = New-ApiStationManifestAuthenticationTag $manifest
        $json = $manifest | ConvertTo-Json -Depth 5
        [System.IO.File]::WriteAllText($manifestPath, $json, (New-Object System.Text.UTF8Encoding($false)))
        Protect-ApiStationBackupFile $manifestPath

        return [pscustomobject]@{
            BackupPath = $backupPath
            ManifestPath = $manifestPath
            DeleteAfterUtc = $manifest.deleteAfterUtc
            Bytes = $manifest.bytes
            Sha256 = $sha256
        }
    }
    catch {
        foreach ($path in @($partialPath, $backupPath, $manifestPath)) {
            if (Test-Path -LiteralPath $path -PathType Leaf) {
                Remove-Item -LiteralPath $path -Force
            }
        }
        throw
    }
    finally {
        if ($null -ne $fileStream) {
            $fileStream.Dispose()
        }
        $process.Dispose()
    }
}

function Open-ApiStationVerifiedBackup {
    param(
        [Parameter(Mandatory = $true)][string]$BackupPath,
        [switch]$AllowExpired
    )

    if (-not [System.IO.Path]::IsPathRooted($BackupPath)) {
        throw 'Backup path must be absolute.'
    }
    $absolute = [System.IO.Path]::GetFullPath($BackupPath)
    [void](Resolve-ApiStationExternalDirectory ([System.IO.Path]::GetDirectoryName($absolute)))
    if (-not (Test-Path -LiteralPath $absolute -PathType Leaf)) {
        throw 'Backup file does not exist.'
    }
    if ([System.IO.Path]::GetFileName($absolute) -notmatch $script:BackupNamePattern) {
        throw 'Backup filename does not match the generated artifact convention.'
    }

    $manifestPath = $absolute + '.manifest.json'
    if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
        throw 'Backup manifest does not exist.'
    }
    $backupItem = Get-Item -LiteralPath $absolute
    $manifestItem = Get-Item -LiteralPath $manifestPath
    if (($backupItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0 -or
            ($manifestItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw 'Backup artifacts must not be filesystem reparse points.'
    }
    try {
        $manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    }
    catch {
        throw 'Backup manifest is not valid JSON.'
    }
    [void](Assert-ApiStationBackupManifest `
        $manifest `
        ([System.IO.Path]::GetFileName($absolute)) `
        -AllowExpired:$AllowExpired)

    $stream = $null
    $sha256 = $null
    try {
        $stream = New-Object System.IO.FileStream(
            $absolute,
            [System.IO.FileMode]::Open,
            [System.IO.FileAccess]::Read,
            [System.IO.FileShare]::Read)
        if ($stream.Length -ne [long]$manifest.bytes) {
            throw 'Backup size verification failed.'
        }
        $sha256 = [System.Security.Cryptography.SHA256]::Create()
        $hashBytes = $sha256.ComputeHash($stream)
        try {
            $actualHash = (($hashBytes | ForEach-Object { $_.ToString('x2') }) -join '')
        }
        finally {
            [Array]::Clear($hashBytes, 0, $hashBytes.Length)
        }
        if ($actualHash -cne $manifest.sha256) {
            throw 'Backup checksum verification failed.'
        }
        $stream.Position = 0
        return [pscustomobject]@{
            BackupPath = $absolute
            ManifestPath = $manifestPath
            Manifest = $manifest
            Stream = $stream
        }
    }
    catch {
        if ($null -ne $stream) {
            $stream.Dispose()
        }
        throw
    }
    finally {
        if ($null -ne $sha256) {
            $sha256.Dispose()
        }
    }
}

function Read-ApiStationBackupManifest {
    param([Parameter(Mandatory = $true)][string]$BackupPath)

    $artifact = Open-ApiStationVerifiedBackup $BackupPath
    try {
        return [pscustomobject]@{
            BackupPath = $artifact.BackupPath
            ManifestPath = $artifact.ManifestPath
            Manifest = $artifact.Manifest
        }
    }
    finally {
        $artifact.Stream.Dispose()
    }
}

function Restore-ApiStationDatabaseBackup {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$BackupPath,
        [Parameter(Mandatory = $true)][string]$TargetDatabase,
        [Parameter(Mandatory = $true)][string]$ConfirmTargetDatabase,
        [Parameter(Mandatory = $true)][string]$Server,
        [ValidateRange(1, 65535)][int]$Port = 3306,
        [Parameter(Mandatory = $true)][string]$Username,
        [Parameter(Mandatory = $true)][string]$MySqlBinDirectory
    )

    Assert-ApiStationRestoreTarget $TargetDatabase $ConfirmTargetDatabase
    $artifact = Open-ApiStationVerifiedBackup $BackupPath
    try {
        $settings = Get-ApiStationMySqlSettings $Server $Port $Username $MySqlBinDirectory
        $quoted = "'$TargetDatabase'"
        $exists = Invoke-ApiStationMySqlQuery $settings "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=$quoted"
        if ($exists -ne '1') {
            throw 'Restore target must be created explicitly before restore.'
        }
        $objectCountSql = "SELECT (" +
            "(SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=$quoted) + " +
            "(SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=$quoted) + " +
            "(SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA=$quoted) + " +
            "(SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=$quoted))"
        $objectCount = Invoke-ApiStationMySqlQuery $settings $objectCountSql
        if ($objectCount -ne '0') {
            throw 'Restore target contains schema objects; restore was refused without changing it.'
        }

        $arguments = @(
        '--protocol=TCP',
        "--host=$($settings.Server)",
        "--port=$($settings.Port)",
        "--user=$($settings.Username)",
        '--default-character-set=utf8mb4',
        '--binary-mode',
        "--database=$TargetDatabase"
    )
        $startInfo = New-ApiStationProcessStartInfo $settings.MySql $arguments $settings.Password
        $startInfo.RedirectStandardInput = $true
        $process = New-Object System.Diagnostics.Process
        $process.StartInfo = $startInfo
        try {
            if (-not $process.Start()) {
                throw 'mysql.exe could not be started for restore.'
            }
            $outputTask = $process.StandardOutput.ReadToEndAsync()
            $errorTask = $process.StandardError.ReadToEndAsync()
            $artifact.Stream.CopyTo($process.StandardInput.BaseStream)
            $process.StandardInput.Close()
            $process.WaitForExit()
            [void]$outputTask.GetAwaiter().GetResult()
            [void]$errorTask.GetAwaiter().GetResult()
            if ($process.ExitCode -ne 0) {
                throw "Database restore failed with exit code $($process.ExitCode); diagnostic output was suppressed and the isolated target was left for controlled cleanup."
            }
        }
        finally {
            $process.Dispose()
        }

        $actual = Get-ApiStationSchemaFacts $settings $TargetDatabase
        $expected = $artifact.Manifest.schema
        foreach ($property in $script:ManifestSchemaProperties) {
            if ([string]$actual[$property] -cne [string]$expected.$property) {
                throw "Restored schema verification failed for $property."
            }
        }

        return [pscustomobject]@{
            TargetDatabase = $TargetDatabase
            MigrationVersion = $actual.migrationVersion
            BusinessTableCount = $actual.businessTableCount
            Verified = $true
        }
    }
    finally {
        $artifact.Stream.Dispose()
    }
}

function Remove-ExpiredApiStationBackups {
    [CmdletBinding(SupportsShouldProcess = $true)]
    param(
        [Parameter(Mandatory = $true)][string]$BackupDirectory,
        [Parameter(Mandatory = $true)][string]$ConfirmDirectory
    )

    $directory = Resolve-ApiStationExternalDirectory $BackupDirectory
    if ($ConfirmDirectory -cne $directory) {
        throw 'Cleanup confirmation must exactly match the resolved backup directory.'
    }

    $removed = 0
    $authenticationKey = Get-ApiStationManifestAuthenticationKey
    [Array]::Clear($authenticationKey, 0, $authenticationKey.Length)
    foreach ($manifestFile in Get-ChildItem -LiteralPath $directory -File -Filter 'apistation-backup-*.sql.manifest.json') {
        $dumpName = $manifestFile.Name.Substring(0, $manifestFile.Name.Length - '.manifest.json'.Length)
        if ($dumpName -notmatch $script:BackupNamePattern) {
            continue
        }
        $dumpPath = Join-Path $directory $dumpName
        if (-not (Test-Path -LiteralPath $dumpPath -PathType Leaf)) {
            continue
        }
        $artifact = $null
        $deleteAfter = $null
        try {
            $artifact = Open-ApiStationVerifiedBackup $dumpPath -AllowExpired
            $deleteAfter = [DateTime]::Parse(
                [string]$artifact.Manifest.deleteAfterUtc,
                [System.Globalization.CultureInfo]::InvariantCulture,
                [System.Globalization.DateTimeStyles]::RoundtripKind)
        }
        catch {
            continue
        }
        finally {
            if ($null -ne $artifact) {
                $artifact.Stream.Dispose()
            }
        }
        if ($deleteAfter.ToUniversalTime() -gt [DateTime]::UtcNow) {
            continue
        }
        if ($PSCmdlet.ShouldProcess($dumpPath, 'remove expired sensitive backup and manifest')) {
            Remove-Item -LiteralPath $dumpPath -Force
            Remove-Item -LiteralPath $manifestFile.FullName -Force
            $removed++
        }
    }
    return $removed
}

Export-ModuleMember -Function @(
    'Assert-ApiStationDatabaseIdentifier',
    'Assert-ApiStationRestoreTarget',
    'Resolve-ApiStationExternalDirectory',
    'New-ApiStationDatabaseBackup',
    'Read-ApiStationBackupManifest',
    'Restore-ApiStationDatabaseBackup',
    'Remove-ExpiredApiStationBackups'
)
