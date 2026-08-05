[CmdletBinding()]
param(
    [string]$ProjectDirectory,
    [switch]$SourceAndClassesOnly
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($ProjectDirectory)) {
    $ProjectDirectory = Join-Path $PSScriptRoot '..\..'
}
$project = [System.IO.Path]::GetFullPath($ProjectDirectory).TrimEnd('\', '/')
if (-not (Test-Path -LiteralPath $project -PathType Container)) {
    Write-Error 'Sensitive-data scan project directory does not exist.'
    exit 1
}

$script:Findings = New-Object System.Collections.Generic.List[string]
$script:TextExtensions = @('.java', '.yml', '.yaml', '.properties', '.xml', '.json', '.ps1', '.psm1')
$script:CommonRules = [ordered]@{
    'PRIVATE_KEY_MATERIAL' = '-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----'
    'AWS_ACCESS_KEY' = '(?<![A-Z0-9])AKIA[0-9A-Z]{16}(?![A-Z0-9])'
    'JDBC_URL_CREDENTIAL' = '(?i)jdbc:mysql://[^\s"'']+(?:password|user)='
    'JAVA_LITERAL_CREDENTIAL' = '(?i)(?:password|secret|token|encryptionKey|hmacKey)\s*=\s*"(?!\$\{|\[REDACTED\])[^"\r\n]{8,}"'
}
$script:EvidenceRules = [ordered]@{
    'SYNTHETIC_PASSWORD_DISCLOSURE' = '(?:StrongPass123!|SyntheticWrongPass456!)'
    'API_SECRET_DISCLOSURE' = '(?<![A-Za-z0-9_-])secret_[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-])'
    'SYNTHETIC_PHONE_DISCLOSURE' = '(?<!\d)13800138000(?!\d)'
    'PRIVATE_KEY_DISCLOSURE' = '-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----'
}

function Add-ApiStationFinding {
    param(
        [Parameter(Mandatory = $true)][string]$Rule,
        [Parameter(Mandatory = $true)][string]$Location
    )

    $normalized = $Location
    if ($normalized.StartsWith($project, [System.StringComparison]::OrdinalIgnoreCase)) {
        $normalized = $normalized.Substring($project.Length).TrimStart('\', '/')
    }
    $entry = "$Rule $normalized"
    if (-not $script:Findings.Contains($entry)) {
        $script:Findings.Add($entry)
    }
}

function Test-ApiStationText {
    param(
        [Parameter(Mandatory = $true)][string]$Text,
        [Parameter(Mandatory = $true)][string]$Location,
        [switch]$Configuration,
        [switch]$Evidence
    )

    foreach ($rule in $script:CommonRules.GetEnumerator()) {
        if ($Text -match $rule.Value) {
            Add-ApiStationFinding $rule.Key $Location
        }
    }
    if ($Configuration -and $Text -match '(?im)^\s*(?:password|secret|token|private[-_.]?key|encryption[-_.]?key)\s*[:=]\s*(?!\$\{)(?!\[REDACTED\])\S.+$') {
        Add-ApiStationFinding 'CONFIG_LITERAL_CREDENTIAL' $Location
    }
    if ($Evidence) {
        foreach ($rule in $script:EvidenceRules.GetEnumerator()) {
            if ($Text -match $rule.Value) {
                Add-ApiStationFinding $rule.Key $Location
            }
        }
    }
}

function Test-ApiStationFile {
    param(
        [Parameter(Mandatory = $true)][System.IO.FileInfo]$File,
        [switch]$Evidence
    )

    try {
        if ($File.Extension -eq '.class') {
            $bytes = [System.IO.File]::ReadAllBytes($File.FullName)
            try {
                $text = [System.Text.Encoding]::ASCII.GetString($bytes)
            }
            finally {
                [Array]::Clear($bytes, 0, $bytes.Length)
            }
            Test-ApiStationText $text $File.FullName -Evidence:$Evidence
            return
        }
        if ($script:TextExtensions -contains $File.Extension.ToLowerInvariant() -or $Evidence) {
            $text = [System.IO.File]::ReadAllText($File.FullName)
            $configuration = $File.Extension -in @('.yml', '.yaml', '.properties', '.xml', '.json')
            Test-ApiStationText $text $File.FullName -Configuration:$configuration -Evidence:$Evidence
        }
    }
    catch {
        Add-ApiStationFinding 'UNREADABLE_SCAN_TARGET' $File.FullName
    }
}

function Test-ApiStationJar {
    param([Parameter(Mandatory = $true)][string]$JarPath)

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        foreach ($entry in $archive.Entries) {
            if ([string]::IsNullOrEmpty($entry.Name)) {
                continue
            }
            $extension = [System.IO.Path]::GetExtension($entry.Name).ToLowerInvariant()
            if ($extension -ne '.class' -and $script:TextExtensions -notcontains $extension) {
                continue
            }
            $stream = $entry.Open()
            $memory = New-Object System.IO.MemoryStream
            try {
                $stream.CopyTo($memory)
                $bytes = $memory.ToArray()
                try {
                    if ($extension -eq '.class') {
                        $text = [System.Text.Encoding]::ASCII.GetString($bytes)
                    }
                    else {
                        $text = [System.Text.Encoding]::UTF8.GetString($bytes)
                    }
                    $configuration = $extension -in @('.yml', '.yaml', '.properties', '.xml', '.json')
                    Test-ApiStationText $text ("$JarPath!/$($entry.FullName)") -Configuration:$configuration
                }
                finally {
                    [Array]::Clear($bytes, 0, $bytes.Length)
                }
            }
            finally {
                $memory.Dispose()
                $stream.Dispose()
            }
        }
    }
    finally {
        $archive.Dispose()
    }
}

$source = Join-Path $project 'src\main'
if (Test-Path -LiteralPath $source -PathType Container) {
    Get-ChildItem -LiteralPath $source -Recurse -File | ForEach-Object {
        Test-ApiStationFile $_
    }
}
$pom = Join-Path $project 'pom.xml'
if (Test-Path -LiteralPath $pom -PathType Leaf) {
    Test-ApiStationFile (Get-Item -LiteralPath $pom)
}
$classes = Join-Path $project 'target\classes'
if (Test-Path -LiteralPath $classes -PathType Container) {
    Get-ChildItem -LiteralPath $classes -Recurse -File | ForEach-Object {
        Test-ApiStationFile $_
    }
}
$ops = Join-Path $project 'ops'
if (Test-Path -LiteralPath $ops -PathType Container) {
    Get-ChildItem -LiteralPath $ops -Recurse -File | ForEach-Object {
        Test-ApiStationFile $_
    }
}

if (-not $SourceAndClassesOnly) {
    $jar = Join-Path $project 'target\ApiStation.jar'
    if (Test-Path -LiteralPath $jar -PathType Leaf) {
        Test-ApiStationJar $jar
    }
    foreach ($evidenceDirectory in @(
        (Join-Path $project 'target\surefire-reports'),
        (Join-Path $project 'target\performance'),
        (Join-Path $project 'target\release-acceptance'))) {
        if (Test-Path -LiteralPath $evidenceDirectory -PathType Container) {
            Get-ChildItem -LiteralPath $evidenceDirectory -Recurse -File | ForEach-Object {
                Test-ApiStationFile $_ -Evidence
            }
        }
    }
    Get-ChildItem -LiteralPath (Join-Path $project 'target') -File -Filter '*.log' -ErrorAction SilentlyContinue |
        ForEach-Object { Test-ApiStationFile $_ -Evidence }
}

if ($script:Findings.Count -gt 0) {
    Write-Output ("Sensitive-data scan failed with {0} finding(s)." -f $script:Findings.Count)
    $script:Findings | Sort-Object | ForEach-Object { Write-Output $_ }
    exit 1
}
Write-Output 'Sensitive-data scan passed with 0 findings.'
exit 0
