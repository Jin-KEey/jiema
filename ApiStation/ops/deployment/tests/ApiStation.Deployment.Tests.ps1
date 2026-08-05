$ErrorActionPreference = 'Stop'
$modulePath = Join-Path (Split-Path $PSScriptRoot -Parent) 'ApiStation.Deployment.psm1'
Import-Module $modulePath -Force -DisableNameChecking
$script:DeploymentModule = Get-Module ApiStation.Deployment

function New-SyntheticArtifact {
    param([Parameter(Mandatory = $true)][string]$Name)

    $path = Join-Path $TestDrive $Name
    [System.IO.File]::WriteAllBytes(
        $path,
        [System.Text.Encoding]::UTF8.GetBytes('synthetic-deployment-artifact-' + $Name))
    return $path
}

function Get-SyntheticHash {
    param([Parameter(Mandatory = $true)][string]$Path)

    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

Describe 'ApiStation deployment safety contract' {
    BeforeEach {
        $script:DeploymentRoot = Join-Path `
            ([System.IO.Path]::GetTempPath()) `
            ('apistation-deployment-test-' + [guid]::NewGuid().ToString('N'))
    }

    AfterEach {
        if (Test-Path -LiteralPath $script:DeploymentRoot) {
            $resolved = [System.IO.Path]::GetFullPath($script:DeploymentRoot)
            $tempRoot = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
            if (-not $resolved.StartsWith($tempRoot, [System.StringComparison]::OrdinalIgnoreCase) -or
                (Split-Path $resolved -Leaf) -notmatch '^apistation-deployment-test-[0-9a-f]{32}$') {
                throw 'Refusing to remove an unexpected deployment test directory.'
            }
            Remove-Item -LiteralPath $resolved -Recurse -Force
        }
    }

    It 'rejects relative, filesystem-root, workspace, and mismatched confirmation paths' {
        { Resolve-ApiStationDeploymentRoot '.\relative' '.\relative' -Create } | Should Throw
        $filesystemRoot = [System.IO.Path]::GetPathRoot($PSScriptRoot)
        { Resolve-ApiStationDeploymentRoot $filesystemRoot $filesystemRoot -Create } | Should Throw
        $projectRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
        { Resolve-ApiStationDeploymentRoot $projectRoot $projectRoot -Create } | Should Throw
        { Resolve-ApiStationDeploymentRoot $script:DeploymentRoot ($script:DeploymentRoot + '-other') -Create } |
            Should Throw
    }

    It 'stages an immutable release only when the trusted SHA-256 matches' {
        $artifact = New-SyntheticArtifact 'ApiStation.jar'
        $expectedHash = Get-SyntheticHash $artifact
        $result = Publish-ApiStationRelease `
            $artifact `
            $expectedHash `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-a' `
            'test'

        $result.Status | Should Be 'STAGED'
        $result.ArtifactSha256 | Should Be $expectedHash
        (Test-Path -LiteralPath (Join-Path $result.ReleaseDirectory 'ApiStation.jar')) | Should Be $true
        (Test-Path -LiteralPath (Join-Path $result.ReleaseDirectory 'release.json')) | Should Be $true
        (Test-Path -LiteralPath (Join-Path $script:DeploymentRoot 'deployment-state.json')) | Should Be $false
    }

    It 'rejects an untrusted hash and refuses to overwrite an existing release' {
        $artifact = New-SyntheticArtifact 'ApiStation.jar'
        $expectedHash = Get-SyntheticHash $artifact
        { Publish-ApiStationRelease `
                $artifact `
                ('0' * 64) `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'release-a' `
                'test' } | Should Throw

        Publish-ApiStationRelease `
            $artifact `
            $expectedHash `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-a' `
            'test' | Out-Null
        { Publish-ApiStationRelease `
                $artifact `
                $expectedHash `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'release-a' `
                'test' } | Should Throw
    }

    It 'promotes two verified releases and performs a one-way rollback' {
        $artifactA = New-SyntheticArtifact 'ApiStation-a.jar'
        $artifactB = New-SyntheticArtifact 'ApiStation-b.jar'
        Publish-ApiStationRelease `
            $artifactA `
            (Get-SyntheticHash $artifactA) `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-a' `
            'test' | Out-Null
        Publish-ApiStationRelease `
            $artifactB `
            (Get-SyntheticHash $artifactB) `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-b' `
            'test' | Out-Null

        Promote-ApiStationRelease `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-a' `
            'test' `
            -SkipHealthCheck `
            -AllowUnverifiedTestPromotion | Out-Null
        Promote-ApiStationRelease `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-b' `
            'test' `
            -SkipHealthCheck `
            -AllowUnverifiedTestPromotion | Out-Null

        $promoted = Get-ApiStationDeploymentStatus `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'test'
        $promoted.CurrentReleaseId | Should Be 'release-b'
        $promoted.PreviousReleaseId | Should Be 'release-a'

        $rollback = Rollback-ApiStationRelease `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'test' `
            -SkipHealthCheck `
            -AllowUnverifiedTestPromotion
        $rollback.Status | Should Be 'ROLLED_BACK'
        $rollback.CurrentReleaseId | Should Be 'release-a'
        (Get-ApiStationDeploymentStatus `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'test').PreviousReleaseId | Should Be $null
        { Rollback-ApiStationRelease `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'test' `
                -SkipHealthCheck `
                -AllowUnverifiedTestPromotion } | Should Throw
    }

    It 'fails closed when a staged artifact is modified after publication' {
        $artifact = New-SyntheticArtifact 'ApiStation.jar'
        Publish-ApiStationRelease `
            $artifact `
            (Get-SyntheticHash $artifact) `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-a' `
            'test' | Out-Null
        $staged = Join-Path $script:DeploymentRoot 'releases\release-a\ApiStation.jar'
        [System.IO.File]::AppendAllText($staged, 'tampered')

        { Promote-ApiStationRelease `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'release-a' `
                'test' `
                -SkipHealthCheck `
                -AllowUnverifiedTestPromotion } | Should Throw
    }

    It 'requires a health gate outside explicit test-only rehearsals' {
        $artifact = New-SyntheticArtifact 'ApiStation.jar'
        Publish-ApiStationRelease `
            $artifact `
            (Get-SyntheticHash $artifact) `
            $script:DeploymentRoot `
            $script:DeploymentRoot `
            'release-a' `
            'prod' | Out-Null

        { Promote-ApiStationRelease `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'release-a' `
                'prod' `
                -SkipHealthCheck `
                -AllowUnverifiedTestPromotion } | Should Throw
        { Promote-ApiStationRelease `
                $script:DeploymentRoot `
                $script:DeploymentRoot `
                'release-a' `
                'prod' } | Should Throw
    }

    It 'checks required environment variable presence without returning values' {
        $names = @('SYNTHETIC_DEPLOY_DB_URL', 'SYNTHETIC_DEPLOY_DB_USERNAME')
        $oldValues = @{}
        foreach ($name in $names) {
            $oldValues[$name] = [System.Environment]::GetEnvironmentVariable($name, 'Process')
            [System.Environment]::SetEnvironmentVariable($name, 'synthetic-present', 'Process')
        }
        try {
            $verified = Assert-ApiStationDeploymentEnvironment `
                -EnvironmentName test `
                -RequiredVariableNames $names
            $verified.Status | Should Be 'PRESENT'
            ($verified.PSObject.Properties.Name -contains 'Values') | Should Be $false
            [System.Environment]::SetEnvironmentVariable($names[1], $null, 'Process')
            { Assert-ApiStationDeploymentEnvironment `
                    -EnvironmentName test `
                    -RequiredVariableNames $names } | Should Throw
        }
        finally {
            foreach ($name in $names) {
                [System.Environment]::SetEnvironmentVariable($name, $oldValues[$name], 'Process')
            }
        }
    }

    It 'accepts only a minimal UP health payload and rejects sensitive details' {
        { & $script:DeploymentModule {
                Assert-ApiStationHealthPayload 200 '{"status":"UP"}'
            } } | Should Not Throw
        { & $script:DeploymentModule {
                Assert-ApiStationHealthPayload 503 '{"status":"DOWN"}'
            } } | Should Throw
        { & $script:DeploymentModule {
                Assert-ApiStationHealthPayload 200 '{"status":"UP","components":{"db":{"status":"UP"}}}'
            } } | Should Throw
        { Test-ApiStationReleaseHealth 'http://127.0.0.1:8080/actuator/health?details=true' } |
            Should Throw
        { Test-ApiStationReleaseHealth 'http://user:pass@127.0.0.1:8080/actuator/health' } |
            Should Throw
    }
}
