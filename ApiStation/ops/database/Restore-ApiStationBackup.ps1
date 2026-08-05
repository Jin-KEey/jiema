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

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'ApiStation.DatabaseBackup.psm1') -Force

Restore-ApiStationDatabaseBackup @PSBoundParameters
