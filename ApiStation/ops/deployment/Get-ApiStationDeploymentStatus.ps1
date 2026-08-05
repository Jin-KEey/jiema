[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$DeploymentRoot,
    [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
    [Parameter(Mandatory = $true)][ValidateSet('test', 'staging', 'prod')][string]$EnvironmentName
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'ApiStation.Deployment.psm1') -Force -DisableNameChecking

Get-ApiStationDeploymentStatus @PSBoundParameters
