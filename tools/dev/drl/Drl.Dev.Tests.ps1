#requires -Version 7.0
$ErrorActionPreference = 'Stop'
$runner = Join-Path $PSScriptRoot 'Drl.Dev.ps1'
$source = if (Test-Path -LiteralPath $runner) { Get-Content -LiteralPath $runner -Raw } else { '' }
$tokens = $parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseInput($source, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count -gt 0) { throw 'Runner must parse before the behavior tests can run.' }
$definitions = $ast.EndBlock.Statements | Where-Object { $_ -is [System.Management.Automation.Language.FunctionDefinitionAst] }
foreach ($definition in $definitions) { . ([scriptblock]::Create($definition.Extent.Text)) }

# Exercise grant decisions with a stub of the existing AUTHZ API. No SQL, credentials or network.
$admin = ConvertTo-SecureString 'stub' -AsPlainText
$persona = @{ UserId = '101'; RoleCode = 'cv_ctsv'; ConfirmEmployment = $false }
$script:grants = @()
$script:posts = 0
$script:loseResponse = $false
$script:rejectRequest = $false
$script:returnedGrantId = '55'
$script:concurrentGrant = $false

function Invoke-DrlRequest($Path, $Token, $Body, $IdempotencyKey) {
    if ($Body) {
        if ($Path -cne "$grantPath" -or $Body.userId -cne '101' -or $Body.roleCode -cne 'cv_ctsv' -or
            $Body.moduleCode -cne 'DRL' -or $null -ne $Body.effectiveTo -or $Body.deniedPermissionCodes.Count -ne 0 -or
            $Body.confirmEmployment -ne $false -or -not [guid]::TryParse($IdempotencyKey, [ref]([guid]::Empty))) {
            throw 'Unexpected seed request.'
        }
        $script:posts++
        if (-not $script:rejectRequest -or $script:concurrentGrant) {
            $script:grants = @(@{ grantId = '55'; grantStatus = 'ACTIVE'; effectiveTo = $null; deniedCount = 0 })
        }
        if ($script:rejectRequest) { return @{ Status = 422; Body = @{ code = 'GRANT_RECIPIENT_INELIGIBLE' } } }
        if ($script:loseResponse) { return $null }
        return @{ Status = 201; Body = @{ grantId = $script:returnedGrantId; reused = $false } }
    }
    if ($Path -notmatch '[?]userId=101&roleCode=cv_ctsv&moduleCode=DRL&status=(ACTIVE|SCHEDULED)&size=2$') {
        throw 'Grant query must target one user, role, module and live status.'
    }
    return @{ Status = 200; Body = @{ items = @($script:grants | Where-Object grantStatus -CEQ $Matches[1]) } }
}

function Assert-Equal($Actual, $Expected) {
    if ($Actual -cne $Expected) { throw "Expected $Expected, got $Actual." }
}

$grantPath = '/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen'
try {
    if (-not (Get-Command Get-DrlSeedGrant -CommandType Function -ErrorAction SilentlyContinue)) {
        throw 'Grant seed behavior is missing.'
    }
    $script:grants = @(@{ grantId = '44'; grantStatus = 'ACTIVE'; effectiveTo = $null; deniedCount = 2 })
    $result = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    Assert-Equal $result.GrantId '44'
    Assert-Equal $result.DeniedCount 2
    Assert-Equal $script:posts 0
} catch {
    throw "RUNNER FAIL [reuse active grant keeping DENY]: $($_.Exception.Message)"
}
Write-Output 'PASS reuse active grant keeping DENY'

foreach ($state in @('SCHEDULED','ACTIVE')) {
    $script:grants = @(@{ grantId = '44'; grantStatus = $state; effectiveTo = '2027-01-01T00:00:00Z'; deniedCount = 0 })
    try {
        $null = Get-DrlSeedGrant $persona $admin
        throw 'A conflicting grant was accepted.'
    } catch {
        if ($_.Exception.Message -notmatch 'grant conflict') { throw }
    }
    Assert-Equal $script:posts 0
    Write-Output "PASS stop on $state finite grant"
}

foreach ($loss in @($false,$true)) {
    $script:grants = @()
    $script:posts = 0
    $script:loseResponse = $loss
    $result = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    Assert-Equal $result.GrantId '55'
    $result = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    Assert-Equal $result.GrantId '55'
    Assert-Equal $script:posts 1
    Write-Output "PASS create and safely rerun (lost response=$loss)"
}

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $true
try {
    $null = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    throw 'Rejected grant POST was reported as successful.'
} catch {
    if ($_.Exception.Message -notmatch 'HTTP 422, GRANT_RECIPIENT_INELIGIBLE') { throw }
}
Assert-Equal $script:posts 1
Write-Output 'PASS report rejected POST without resending'

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $false
$script:loseResponse = $false
$script:returnedGrantId = '56'
try {
    $null = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    throw 'A contradictory read-back was accepted.'
} catch {
    if ($_.Exception.Message -notmatch 'could not be reconciled') { throw }
}
Assert-Equal $script:posts 1
Write-Output 'PASS detect mismatched successful POST and grant read-back'

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $true
$script:concurrentGrant = $true
try {
    $null = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    throw 'Rejected POST was concealed by a concurrent grant.'
} catch {
    if ($_.Exception.Message -notmatch 'HTTP 422, GRANT_RECIPIENT_INELIGIBLE') { throw }
}
Assert-Equal $script:posts 1
Write-Output 'PASS report rejected POST even when read-back finds a concurrent grant'

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $false
$script:concurrentGrant = $false
$script:returnedGrantId = '55'
$result = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin)
Assert-Equal $result.Outcome 'MISSING'
Assert-Equal $script:posts 0
Write-Output 'PASS default Check leaves a missing grant unchanged'

Write-Output 'DRL DEV runner: 9 passed, 0 failed, 0 skipped (AUTHZ API STUB).'
