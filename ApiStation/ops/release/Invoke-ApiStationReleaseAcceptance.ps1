[CmdletBinding()]
param(
    [string]$ProjectDirectory,
    [ValidateSet('Source', 'Final')][string]$Mode = 'Source'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

try {
    if ([string]::IsNullOrWhiteSpace($ProjectDirectory)) {
        $ProjectDirectory = Join-Path $PSScriptRoot '..\..'
    }
    $project = [System.IO.Path]::GetFullPath($ProjectDirectory).TrimEnd('\', '/')
    $module = Join-Path $PSScriptRoot 'ApiStation.ReleaseAcceptance.psm1'
    Import-Module $module -Force -DisableNameChecking
    $report = Invoke-ApiStationReleaseAcceptance -ProjectDirectory $project -Mode $Mode

    $reportDirectory = Join-Path $project 'target\release-acceptance'
    [System.IO.Directory]::CreateDirectory($reportDirectory) | Out-Null
    $reportPath = Join-Path $reportDirectory 'release-acceptance.json'
    $temporaryPath = Join-Path $reportDirectory 'release-acceptance.json.tmp'
    $encoding = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText(
        $temporaryPath,
        ($report | ConvertTo-Json -Depth 8),
        $encoding)
    Move-Item -LiteralPath $temporaryPath -Destination $reportPath -Force

    if ($report.softwareReleaseCandidate -ne 'ACCEPTED') {
        Write-Error 'ApiStation software release candidate was rejected.'
        exit 1
    }
    Write-Output ("ApiStation {0} release acceptance passed; production cutover is not authorized." -f $Mode.ToLowerInvariant())
    exit 0
}
catch {
    Write-Error 'ApiStation release acceptance could not be completed.'
    exit 1
}
