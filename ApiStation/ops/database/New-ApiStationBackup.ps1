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

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'ApiStation.DatabaseBackup.psm1') -Force

New-ApiStationDatabaseBackup @PSBoundParameters
