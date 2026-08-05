Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:ProjectDirectory = [System.IO.Path]::GetFullPath(
    (Join-Path $PSScriptRoot '..\..')).TrimEnd('\', '/')
$script:StateFileName = 'deployment-state.json'
$script:ReleaseManifestFileName = 'release.json'
$script:ArtifactFileName = 'ApiStation.jar'

if ($null -eq ([System.Management.Automation.PSTypeName]'ApiStation.Deployment.NativeMethods').Type) {
    Add-Type -TypeDefinition @'
using System.Runtime.InteropServices;

namespace ApiStation.Deployment
{
    public static class NativeMethods
    {
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        public static extern bool MoveFileEx(string existingFileName, string newFileName, int flags);
    }
}
'@
}

function Test-ApiStationPathWithin {
    param(
        [Parameter(Mandatory = $true)][string]$Candidate,
        [Parameter(Mandatory = $true)][string]$Parent
    )

    $candidatePath = [System.IO.Path]::GetFullPath($Candidate).TrimEnd('\', '/')
    $parentPath = [System.IO.Path]::GetFullPath($Parent).TrimEnd('\', '/')
    if ($candidatePath.Equals($parentPath, [System.StringComparison]::OrdinalIgnoreCase)) {
        return $true
    }
    return $candidatePath.StartsWith(
        $parentPath + [System.IO.Path]::DirectorySeparatorChar,
        [System.StringComparison]::OrdinalIgnoreCase)
}

function Assert-ApiStationNoReparsePoint {
    param([Parameter(Mandatory = $true)][string]$Path)

    $fullPath = [System.IO.Path]::GetFullPath($Path)
    $root = [System.IO.Path]::GetPathRoot($fullPath)
    $current = $root.TrimEnd('\', '/')
    $relative = $fullPath.Substring($root.Length).TrimStart('\', '/')
    foreach ($segment in $relative.Split(@('\', '/'), [System.StringSplitOptions]::RemoveEmptyEntries)) {
        $current = Join-Path $current $segment
        if (-not (Test-Path -LiteralPath $current)) {
            break
        }
        $item = Get-Item -LiteralPath $current -Force
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
            throw 'Deployment paths must not contain reparse points.'
        }
    }
}

function Resolve-ApiStationDeploymentRoot {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
        [switch]$Create
    )

    if (-not [System.IO.Path]::IsPathRooted($DeploymentRoot)) {
        throw 'The deployment root must be an absolute path.'
    }
    if ($DeploymentRoot.StartsWith('\\')) {
        throw 'The safe default deployment root must be on a local volume.'
    }

    $fullPath = [System.IO.Path]::GetFullPath($DeploymentRoot).TrimEnd('\', '/')
    $confirmedPath = [System.IO.Path]::GetFullPath($ConfirmDeploymentRoot).TrimEnd('\', '/')
    if (-not $fullPath.Equals($confirmedPath, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'The deployment root confirmation does not match the resolved path.'
    }

    $filesystemRoot = [System.IO.Path]::GetPathRoot($fullPath).TrimEnd('\', '/')
    if ($fullPath.Equals($filesystemRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'A filesystem root cannot be used as the deployment root.'
    }
    if (Test-ApiStationPathWithin $fullPath $script:ProjectDirectory) {
        throw 'The deployment root must be outside the project workspace.'
    }

    Assert-ApiStationNoReparsePoint $fullPath
    if (-not (Test-Path -LiteralPath $fullPath)) {
        if (-not $Create) {
            throw 'The deployment root does not exist.'
        }
        New-Item -ItemType Directory -Path $fullPath -Force | Out-Null
    }

    $item = Get-Item -LiteralPath $fullPath -Force
    if (-not $item.PSIsContainer) {
        throw 'The deployment root must be a directory.'
    }
    Assert-ApiStationNoReparsePoint $item.FullName
    return $item.FullName.TrimEnd('\', '/')
}

function Assert-ApiStationReleaseId {
    param([Parameter(Mandatory = $true)][string]$ReleaseId)

    if ($ReleaseId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$') {
        throw 'The release identifier is invalid.'
    }
}

function Assert-ApiStationEnvironmentName {
    param([Parameter(Mandatory = $true)][string]$EnvironmentName)

    if ($EnvironmentName -notin @('test', 'staging', 'prod')) {
        throw 'The environment name must be test, staging, or prod.'
    }
}

function Assert-ApiStationDeploymentEnvironment {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$EnvironmentName,
        [string[]]$RequiredVariableNames = @('DB_URL', 'DB_USERNAME', 'DB_PASSWORD', 'REDIS_HOST')
    )

    Assert-ApiStationEnvironmentName $EnvironmentName
    if ($null -eq $RequiredVariableNames -or $RequiredVariableNames.Count -eq 0) {
        throw 'At least one required deployment environment variable must be declared.'
    }
    $missing = New-Object System.Collections.Generic.List[string]
    foreach ($name in $RequiredVariableNames) {
        if ($name -notmatch '^[A-Z][A-Z0-9_]{0,127}$') {
            throw 'A deployment environment variable name is invalid.'
        }
        $value = [System.Environment]::GetEnvironmentVariable($name, 'Process')
        if ([string]::IsNullOrWhiteSpace($value)) {
            $missing.Add($name)
        }
    }
    if ($missing.Count -gt 0) {
        throw ('Missing required deployment environment variables: ' + ($missing -join ', '))
    }
    return [pscustomobject]@{
        EnvironmentName = $EnvironmentName
        VerifiedVariableNames = @($RequiredVariableNames)
        Status = 'PRESENT'
    }
}

function Assert-ApiStationExpectedSha256 {
    param([Parameter(Mandatory = $true)][string]$ExpectedSha256)

    if ($ExpectedSha256 -notmatch '^[0-9a-fA-F]{64}$') {
        throw 'The expected SHA-256 must contain exactly 64 hexadecimal characters.'
    }
}

function Resolve-ApiStationArtifact {
    param([Parameter(Mandatory = $true)][string]$ArtifactPath)

    if (-not [System.IO.Path]::IsPathRooted($ArtifactPath)) {
        throw 'The artifact path must be absolute.'
    }
    $fullPath = [System.IO.Path]::GetFullPath($ArtifactPath)
    if (-not (Test-Path -LiteralPath $fullPath -PathType Leaf)) {
        throw 'The deployment artifact does not exist.'
    }
    Assert-ApiStationNoReparsePoint $fullPath
    $item = Get-Item -LiteralPath $fullPath -Force
    if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw 'The deployment artifact must not be a reparse point.'
    }
    if (-not $item.Extension.Equals('.jar', [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'The deployment artifact must be a JAR file.'
    }
    if ($item.Length -le 0) {
        throw 'The deployment artifact must not be empty.'
    }
    return $item
}

function Write-ApiStationJsonFile {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)]$Value
    )

    $json = $Value | ConvertTo-Json -Depth 6
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $json, $utf8)
}

function Write-ApiStationAtomicJsonFile {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)]$Value
    )

    $directory = Split-Path $Path -Parent
    Assert-ApiStationNoReparsePoint $directory
    if (Test-Path -LiteralPath $Path) {
        Assert-ApiStationNoReparsePoint $Path
    }
    $temporaryPath = Join-Path $directory ('.deployment-state-' + [guid]::NewGuid().ToString('N') + '.tmp')
    try {
        Write-ApiStationJsonFile $temporaryPath $Value
        if (Test-Path -LiteralPath $Path) {
            $replaceExisting = 0x1
            $writeThrough = 0x8
            if (-not [ApiStation.Deployment.NativeMethods]::MoveFileEx(
                    $temporaryPath,
                    $Path,
                    ($replaceExisting -bor $writeThrough))) {
                $errorCode = [System.Runtime.InteropServices.Marshal]::GetLastWin32Error()
                throw (New-Object System.ComponentModel.Win32Exception($errorCode))
            }
        }
        else {
            Move-Item -LiteralPath $temporaryPath -Destination $Path
        }
    }
    finally {
        if (Test-Path -LiteralPath $temporaryPath) {
            Remove-Item -LiteralPath $temporaryPath -Force
        }
    }
}

function Get-ApiStationReleaseDirectory {
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ReleaseId
    )

    Assert-ApiStationReleaseId $ReleaseId
    return Join-Path (Join-Path $DeploymentRoot 'releases') $ReleaseId
}

function Read-ApiStationReleaseManifest {
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ReleaseId,
        [Parameter(Mandatory = $true)][string]$EnvironmentName
    )

    Assert-ApiStationEnvironmentName $EnvironmentName
    $releaseDirectory = Get-ApiStationReleaseDirectory $DeploymentRoot $ReleaseId
    $manifestPath = Join-Path $releaseDirectory $script:ReleaseManifestFileName
    $artifactPath = Join-Path $releaseDirectory $script:ArtifactFileName
    if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf) -or
        -not (Test-Path -LiteralPath $artifactPath -PathType Leaf)) {
        throw 'The release is incomplete.'
    }
    Assert-ApiStationNoReparsePoint $releaseDirectory

    try {
        $manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    }
    catch {
        throw 'The release manifest is invalid.'
    }
    if ($null -eq $manifest -or [int]$manifest.formatVersion -ne 1 -or
        [string]$manifest.releaseId -ne $ReleaseId -or
        [string]$manifest.environmentName -ne $EnvironmentName -or
        [string]$manifest.artifactFile -ne $script:ArtifactFileName -or
        [long]$manifest.bytes -le 0 -or
        [string]$manifest.sha256 -notmatch '^[0-9a-f]{64}$') {
        throw 'The release manifest shape is invalid.'
    }

    $artifact = Get-Item -LiteralPath $artifactPath -Force
    if (($artifact.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0 -or
        $artifact.Length -ne [long]$manifest.bytes) {
        throw 'The staged artifact size does not match the release manifest.'
    }
    $actualHash = (Get-FileHash -LiteralPath $artifactPath -Algorithm SHA256).Hash.ToLowerInvariant()
    if (-not $actualHash.Equals([string]$manifest.sha256, [System.StringComparison]::Ordinal)) {
        throw 'The staged artifact hash does not match the release manifest.'
    }
    return $manifest
}

function Publish-ApiStationRelease {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$ArtifactPath,
        [Parameter(Mandatory = $true)][string]$ExpectedSha256,
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ReleaseId,
        [Parameter(Mandatory = $true)][string]$EnvironmentName
    )

    Assert-ApiStationReleaseId $ReleaseId
    Assert-ApiStationEnvironmentName $EnvironmentName
    Assert-ApiStationExpectedSha256 $ExpectedSha256
    $root = Resolve-ApiStationDeploymentRoot $DeploymentRoot $ConfirmDeploymentRoot -Create
    $artifact = Resolve-ApiStationArtifact $ArtifactPath
    if (Test-ApiStationPathWithin $artifact.FullName $root) {
        throw 'The source artifact must be outside the deployment root.'
    }

    $actualSourceHash = (Get-FileHash -LiteralPath $artifact.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    if (-not $actualSourceHash.Equals($ExpectedSha256.ToLowerInvariant(), [System.StringComparison]::Ordinal)) {
        throw 'The source artifact does not match the trusted expected SHA-256.'
    }

    $releaseDirectory = Get-ApiStationReleaseDirectory $root $ReleaseId
    if (Test-Path -LiteralPath $releaseDirectory) {
        throw 'The release identifier already exists and cannot be overwritten.'
    }
    $releasesDirectory = Split-Path $releaseDirectory -Parent
    if (-not (Test-Path -LiteralPath $releasesDirectory)) {
        New-Item -ItemType Directory -Path $releasesDirectory | Out-Null
    }
    Assert-ApiStationNoReparsePoint $releasesDirectory

    New-Item -ItemType Directory -Path $releaseDirectory | Out-Null
    try {
        $destinationArtifact = Join-Path $releaseDirectory $script:ArtifactFileName
        Copy-Item -LiteralPath $artifact.FullName -Destination $destinationArtifact
        $stagedArtifact = Get-Item -LiteralPath $destinationArtifact -Force
        $stagedHash = (Get-FileHash -LiteralPath $destinationArtifact -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($stagedArtifact.Length -ne $artifact.Length -or
            -not $stagedHash.Equals($actualSourceHash, [System.StringComparison]::Ordinal)) {
            throw 'The staged artifact differs from the trusted source artifact.'
        }

        $manifest = [ordered]@{
            formatVersion = 1
            releaseId = $ReleaseId
            environmentName = $EnvironmentName
            artifactFile = $script:ArtifactFileName
            bytes = [long]$stagedArtifact.Length
            sha256 = $stagedHash
            createdAtUtc = [DateTime]::UtcNow.ToString('o')
        }
        Write-ApiStationJsonFile (Join-Path $releaseDirectory $script:ReleaseManifestFileName) $manifest
        Read-ApiStationReleaseManifest $root $ReleaseId $EnvironmentName | Out-Null
    }
    catch {
        if (Test-Path -LiteralPath $releaseDirectory) {
            Remove-Item -LiteralPath $releaseDirectory -Recurse -Force
        }
        throw
    }

    return [pscustomobject]@{
        ReleaseId = $ReleaseId
        EnvironmentName = $EnvironmentName
        ArtifactSha256 = $actualSourceHash
        ArtifactBytes = [long]$artifact.Length
        ReleaseDirectory = $releaseDirectory
        Status = 'STAGED'
    }
}

function Read-ApiStationDeploymentState {
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$EnvironmentName
    )

    $statePath = Join-Path $DeploymentRoot $script:StateFileName
    if (-not (Test-Path -LiteralPath $statePath)) {
        return $null
    }
    Assert-ApiStationNoReparsePoint $statePath
    try {
        $state = Get-Content -LiteralPath $statePath -Raw -Encoding UTF8 | ConvertFrom-Json
    }
    catch {
        throw 'The deployment state file is invalid.'
    }
    if ($null -eq $state -or [int]$state.formatVersion -ne 1 -or
        [string]$state.environmentName -ne $EnvironmentName -or
        $null -eq $state.current -or
        [string]$state.current.releaseId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$' -or
        [string]$state.current.sha256 -notmatch '^[0-9a-f]{64}$') {
        throw 'The deployment state shape is invalid.'
    }
    if ($null -ne $state.previous) {
        if ([string]$state.previous.releaseId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$' -or
            [string]$state.previous.sha256 -notmatch '^[0-9a-f]{64}$') {
            throw 'The previous deployment state shape is invalid.'
        }
    }

    $currentManifest = Read-ApiStationReleaseManifest `
        $DeploymentRoot ([string]$state.current.releaseId) $EnvironmentName
    if (-not ([string]$currentManifest.sha256).Equals(
            [string]$state.current.sha256,
            [System.StringComparison]::Ordinal)) {
        throw 'The current deployment state does not match its release manifest.'
    }
    if ($null -ne $state.previous) {
        $previousManifest = Read-ApiStationReleaseManifest `
            $DeploymentRoot ([string]$state.previous.releaseId) $EnvironmentName
        if (-not ([string]$previousManifest.sha256).Equals(
                [string]$state.previous.sha256,
                [System.StringComparison]::Ordinal)) {
            throw 'The previous deployment state does not match its release manifest.'
        }
    }
    return $state
}

function Assert-ApiStationHealthPayload {
    param(
        [Parameter(Mandatory = $true)][int]$StatusCode,
        [Parameter(Mandatory = $true)][string]$Content
    )

    if ($StatusCode -ne 200) {
        throw 'The candidate health endpoint did not return HTTP 200.'
    }
    try {
        $payload = $Content | ConvertFrom-Json
    }
    catch {
        throw 'The candidate health response is not valid JSON.'
    }
    if ($null -eq $payload -or [string]$payload.status -ne 'UP') {
        throw 'The candidate health status is not UP.'
    }
    if ($null -ne $payload.PSObject.Properties['components'] -or
        $null -ne $payload.PSObject.Properties['details']) {
        throw 'The candidate health response exposes component details.'
    }
}

function Test-ApiStationReleaseHealth {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$HealthUri,
        [ValidateRange(1, 60)][int]$TimeoutSeconds = 10,
        [switch]$AllowNonLoopbackHealthUri
    )

    try {
        $uri = [System.Uri]$HealthUri
    }
    catch {
        throw 'The health URI is invalid.'
    }
    if (-not $uri.IsAbsoluteUri -or $uri.Scheme -notin @('http', 'https') -or
        -not [string]::IsNullOrEmpty($uri.UserInfo) -or
        -not [string]::IsNullOrEmpty($uri.Query) -or
        -not [string]::IsNullOrEmpty($uri.Fragment) -or
        $uri.AbsolutePath -notin @('/actuator/health', '/actuator/health/readiness')) {
        throw 'The health URI must be an absolute HTTP(S) health or readiness endpoint without credentials or query data.'
    }
    if (-not $uri.IsLoopback -and -not $AllowNonLoopbackHealthUri) {
        throw 'Non-loopback health endpoints require explicit approval.'
    }

    try {
        $response = Invoke-WebRequest `
            -Uri $uri.AbsoluteUri `
            -Method Get `
            -UseBasicParsing `
            -TimeoutSec $TimeoutSeconds `
            -ErrorAction Stop
    }
    catch {
        throw 'The candidate health request failed.'
    }
    Assert-ApiStationHealthPayload ([int]$response.StatusCode) ([string]$response.Content)
    return [pscustomobject]@{
        Status = 'UP'
        Endpoint = $uri.AbsolutePath
    }
}

function Assert-ApiStationPromotionHealthGate {
    param(
        [Parameter(Mandatory = $true)][string]$EnvironmentName,
        [string]$HealthUri,
        [int]$TimeoutSeconds,
        [switch]$AllowNonLoopbackHealthUri,
        [switch]$SkipHealthCheck,
        [switch]$AllowUnverifiedTestPromotion
    )

    if ($SkipHealthCheck) {
        if ($EnvironmentName -ne 'test' -or -not $AllowUnverifiedTestPromotion) {
            throw 'Health checks can only be bypassed by an explicit test-only rehearsal.'
        }
        return
    }
    if ([string]::IsNullOrWhiteSpace($HealthUri)) {
        throw 'A candidate health URI is required before promotion or rollback.'
    }
    Test-ApiStationReleaseHealth `
        $HealthUri `
        -TimeoutSeconds $TimeoutSeconds `
        -AllowNonLoopbackHealthUri:$AllowNonLoopbackHealthUri | Out-Null
}

function Promote-ApiStationRelease {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ReleaseId,
        [Parameter(Mandatory = $true)][string]$EnvironmentName,
        [string]$HealthUri,
        [ValidateRange(1, 60)][int]$HealthTimeoutSeconds = 10,
        [switch]$AllowNonLoopbackHealthUri,
        [switch]$SkipHealthCheck,
        [switch]$AllowUnverifiedTestPromotion
    )

    Assert-ApiStationReleaseId $ReleaseId
    Assert-ApiStationEnvironmentName $EnvironmentName
    $root = Resolve-ApiStationDeploymentRoot $DeploymentRoot $ConfirmDeploymentRoot
    $candidateManifest = Read-ApiStationReleaseManifest $root $ReleaseId $EnvironmentName
    Assert-ApiStationPromotionHealthGate `
        $EnvironmentName `
        $HealthUri `
        $HealthTimeoutSeconds `
        -AllowNonLoopbackHealthUri:$AllowNonLoopbackHealthUri `
        -SkipHealthCheck:$SkipHealthCheck `
        -AllowUnverifiedTestPromotion:$AllowUnverifiedTestPromotion

    $existingState = Read-ApiStationDeploymentState $root $EnvironmentName
    if ($null -ne $existingState -and [string]$existingState.current.releaseId -eq $ReleaseId) {
        return [pscustomobject]@{
            EnvironmentName = $EnvironmentName
            CurrentReleaseId = $ReleaseId
            PreviousReleaseId = if ($null -eq $existingState.previous) { $null } else { [string]$existingState.previous.releaseId }
            Status = 'ALREADY_CURRENT'
        }
    }

    $previous = $null
    if ($null -ne $existingState) {
        $previous = [ordered]@{
            releaseId = [string]$existingState.current.releaseId
            sha256 = [string]$existingState.current.sha256
        }
    }
    $state = [ordered]@{
        formatVersion = 1
        environmentName = $EnvironmentName
        current = [ordered]@{
            releaseId = $ReleaseId
            sha256 = [string]$candidateManifest.sha256
        }
        previous = $previous
        lastAction = 'PROMOTE'
        updatedAtUtc = [DateTime]::UtcNow.ToString('o')
    }
    Write-ApiStationAtomicJsonFile (Join-Path $root $script:StateFileName) $state
    return [pscustomobject]@{
        EnvironmentName = $EnvironmentName
        CurrentReleaseId = $ReleaseId
        PreviousReleaseId = if ($null -eq $previous) { $null } else { [string]$previous.releaseId }
        Status = 'PROMOTED'
    }
}

function Rollback-ApiStationRelease {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
        [Parameter(Mandatory = $true)][string]$EnvironmentName,
        [string]$HealthUri,
        [ValidateRange(1, 60)][int]$HealthTimeoutSeconds = 10,
        [switch]$AllowNonLoopbackHealthUri,
        [switch]$SkipHealthCheck,
        [switch]$AllowUnverifiedTestPromotion
    )

    Assert-ApiStationEnvironmentName $EnvironmentName
    $root = Resolve-ApiStationDeploymentRoot $DeploymentRoot $ConfirmDeploymentRoot
    $existingState = Read-ApiStationDeploymentState $root $EnvironmentName
    if ($null -eq $existingState -or $null -eq $existingState.previous) {
        throw 'No verified previous release is available for rollback.'
    }
    Assert-ApiStationPromotionHealthGate `
        $EnvironmentName `
        $HealthUri `
        $HealthTimeoutSeconds `
        -AllowNonLoopbackHealthUri:$AllowNonLoopbackHealthUri `
        -SkipHealthCheck:$SkipHealthCheck `
        -AllowUnverifiedTestPromotion:$AllowUnverifiedTestPromotion

    $previousManifest = Read-ApiStationReleaseManifest `
        $root ([string]$existingState.previous.releaseId) $EnvironmentName
    $state = [ordered]@{
        formatVersion = 1
        environmentName = $EnvironmentName
        current = [ordered]@{
            releaseId = [string]$existingState.previous.releaseId
            sha256 = [string]$previousManifest.sha256
        }
        previous = $null
        lastAction = 'ROLLBACK'
        updatedAtUtc = [DateTime]::UtcNow.ToString('o')
    }
    Write-ApiStationAtomicJsonFile (Join-Path $root $script:StateFileName) $state
    return [pscustomobject]@{
        EnvironmentName = $EnvironmentName
        CurrentReleaseId = [string]$existingState.previous.releaseId
        RolledBackFromReleaseId = [string]$existingState.current.releaseId
        Status = 'ROLLED_BACK'
    }
}

function Get-ApiStationDeploymentStatus {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$DeploymentRoot,
        [Parameter(Mandatory = $true)][string]$ConfirmDeploymentRoot,
        [Parameter(Mandatory = $true)][string]$EnvironmentName
    )

    Assert-ApiStationEnvironmentName $EnvironmentName
    $root = Resolve-ApiStationDeploymentRoot $DeploymentRoot $ConfirmDeploymentRoot
    $state = Read-ApiStationDeploymentState $root $EnvironmentName
    if ($null -eq $state) {
        return [pscustomobject]@{
            EnvironmentName = $EnvironmentName
            CurrentReleaseId = $null
            PreviousReleaseId = $null
            LastAction = $null
            Status = 'EMPTY'
        }
    }
    return [pscustomobject]@{
        EnvironmentName = $EnvironmentName
        CurrentReleaseId = [string]$state.current.releaseId
        PreviousReleaseId = if ($null -eq $state.previous) { $null } else { [string]$state.previous.releaseId }
        LastAction = [string]$state.lastAction
        Status = 'VERIFIED'
    }
}

Export-ModuleMember -Function @(
    'Resolve-ApiStationDeploymentRoot',
    'Assert-ApiStationDeploymentEnvironment',
    'Publish-ApiStationRelease',
    'Promote-ApiStationRelease',
    'Rollback-ApiStationRelease',
    'Test-ApiStationReleaseHealth',
    'Get-ApiStationDeploymentStatus'
)
