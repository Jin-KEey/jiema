[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][ValidateSet('test', 'staging', 'prod')][string]$EnvironmentName,
    [string[]]$RequiredVariableNames = @('DB_URL', 'DB_USERNAME', 'DB_PASSWORD', 'REDIS_HOST')
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'ApiStation.Deployment.psm1') -Force -DisableNameChecking

Assert-ApiStationDeploymentEnvironment `
    -EnvironmentName $EnvironmentName `
    -RequiredVariableNames $RequiredVariableNames
