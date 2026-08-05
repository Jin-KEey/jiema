[CmdletBinding()]
param(
    [string]$TestPath
)

$ErrorActionPreference = 'Stop'

try {
    if ([string]::IsNullOrWhiteSpace($TestPath)) {
        $TestPath = Join-Path $PSScriptRoot 'tests\ApiStation.Deployment.Tests.ps1'
    }
    $absolute = [System.IO.Path]::GetFullPath($TestPath)
    if (-not (Test-Path -LiteralPath $absolute -PathType Leaf)) {
        throw 'The deployment safety test file does not exist.'
    }
    Import-Module Pester -ErrorAction Stop
    $result = Invoke-Pester -Script $absolute -PassThru
    if ($null -eq $result -or $result.TotalCount -le 0 -or $result.FailedCount -gt 0) {
        Write-Error 'Deployment safety contracts failed.'
        exit 1
    }
    Write-Output ("Deployment safety contracts passed: {0}." -f $result.PassedCount)
    exit 0
}
catch {
    Write-Error 'Deployment safety contracts could not be completed.'
    exit 1
}
