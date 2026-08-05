[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$DeploymentRoot,
    [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
    [Parameter(Mandatory = $true)][string]$ReleaseId,
    [Parameter(Mandatory = $true)][ValidateSet('test', 'staging', 'prod')][string]$EnvironmentName,
    [string]$HealthUri,
    [ValidateRange(1, 60)][int]$HealthTimeoutSeconds = 10,
    [switch]$AllowNonLoopbackHealthUri,
    [switch]$SkipHealthCheck,
    [switch]$AllowUnverifiedTestPromotion
)

$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'ApiStation.Deployment.psm1') -Force -DisableNameChecking

Promote-ApiStationRelease @PSBoundParameters
