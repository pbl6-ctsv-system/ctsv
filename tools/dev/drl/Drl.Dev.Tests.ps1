#requires -Version 7.0
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$runner = Join-Path $PSScriptRoot 'Drl.Dev.ps1'
$source = if (Test-Path -LiteralPath $runner) { Get-Content -LiteralPath $runner -Raw } else { '' }
$tokens = $parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseInput($source, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count -gt 0) { throw 'Runner must parse before the behavior tests can run.' }
$definitions = $ast.EndBlock.Statements | Where-Object { $_ -is [System.Management.Automation.Language.FunctionDefinitionAst] }
foreach ($definition in $definitions) { . ([scriptblock]::Create($definition.Extent.Text)) }

# Exercise grant decisions with a stub of the existing AUTHZ API. No SQL, credentials or network.
$authPath = '/api/xac-thuc'
$bootstrapPath = '/api/ctsv/nen-tang/toi/quyen-han'
$adminPath = '/api/ctsv/nen-tang/quan-tri/phan-quyen'
$grantPath = "$adminPath/cap-quyen"
$admin = ConvertTo-SecureString 'stub' -AsPlainText
$persona = @{ UserId = '101'; RoleCode = 'cv_ctsv'; ConfirmEmployment = $false }
$script:grants = @()
$script:posts = 0
$script:loseResponse = $false
$script:rejectRequest = $false
$script:rejectErrorField = 'errorCode'
$script:returnedGrantId = '55'
$script:concurrentGrant = $false
$script:passed = 0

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
        if ($script:rejectRequest) { return @{ Status = 422; Body = @{ $script:rejectErrorField = 'GRANT_RECIPIENT_INELIGIBLE' } } }
        if ($script:loseResponse) { return $null }
        return @{ Status = 201; Body = @{ grantId = $script:returnedGrantId; reused = $false } }
    }
    if ($Path -notmatch '[?]userId=101&roleCode=cv_ctsv&moduleCode=DRL&status=(ACTIVE|SCHEDULED)&size=2\z') {
        throw 'Grant query must target one user, role, module and live status.'
    }
    return @{ Status = 200; Body = @{ items = @($script:grants | Where-Object grantStatus -CEQ $Matches[1]) } }
}

function Assert-Equal($Actual, $Expected) {
    if ($Actual -cne $Expected) { throw "Expected $Expected, got $Actual." }
}

function Write-Pass([string]$Message) {
    $script:passed++
    Write-Output "PASS $Message"
}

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
Write-Pass 'reuse active grant keeping DENY'

foreach ($state in @('SCHEDULED','ACTIVE')) {
    $script:grants = @(@{ grantId = '44'; grantStatus = $state; effectiveTo = '2027-01-01T00:00:00Z'; deniedCount = 0 })
    try {
        $null = Get-DrlSeedGrant $persona $admin
        throw 'A conflicting grant was accepted.'
    } catch {
        if ($_.Exception.Message -notmatch 'grant conflict') { throw }
    }
    Assert-Equal $script:posts 0
    Write-Pass "stop on $state finite grant"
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
    Write-Pass "create and safely rerun (lost response=$loss)"
}

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $true
$script:rejectErrorField = 'errorCode'
try {
    $null = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    throw 'Rejected grant POST was reported as successful.'
} catch {
    if ($_.Exception.Message -notmatch 'HTTP 422, GRANT_RECIPIENT_INELIGIBLE') { throw }
}
Assert-Equal $script:posts 1
Write-Pass 'report rejected POST without resending'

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
Write-Pass 'detect mismatched successful POST and grant read-back'

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $true
$script:rejectErrorField = 'errorCode'
$script:concurrentGrant = $true
try {
    $null = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    throw 'Rejected POST was concealed by a concurrent grant.'
} catch {
    if ($_.Exception.Message -notmatch 'HTTP 422, GRANT_RECIPIENT_INELIGIBLE') { throw }
}
Assert-Equal $script:posts 1
Write-Pass 'report rejected POST even when read-back finds a concurrent grant'

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $false
$script:concurrentGrant = $false
$script:returnedGrantId = '55'
$result = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin)
Assert-Equal $result.Outcome 'MISSING'
Assert-Equal $script:posts 0
Write-Pass 'default Check leaves a missing grant unchanged'

$script:grants = @()
$script:posts = 0
$script:rejectRequest = $true
$script:rejectErrorField = 'code'
$script:concurrentGrant = $false
try {
    $null = Set-DrlSeedGrant $persona $admin (Get-DrlSeedGrant $persona $admin) -Apply
    throw 'Rejected grant POST with legacy code was reported as successful.'
} catch {
    if ($_.Exception.Message -notmatch 'HTTP 422, GRANT_RECIPIENT_INELIGIBLE') { throw }
}
Assert-Equal $script:posts 1
Assert-Equal (Get-DrlErrorCode @{ errorCode = 'DRL_FORM_CONFLICT'; code = 'LEGACY_CODE' }) 'DRL_FORM_CONFLICT'
Assert-Equal (Get-DrlErrorCode @{ code = 'AUTH_INVALID_CREDENTIALS' }) 'AUTH_INVALID_CREDENTIALS'
Write-Pass 'support both ProblemDetail errorCode and legacy code'

Assert-Equal (Get-DrlErrorCode @{ errorCode = "GRANT_RECIPIENT_INELIGIBLE`n" }) 'UNKNOWN'
Assert-Equal (Get-DrlErrorCode @{ code = "AUTH_INVALID_CREDENTIALS`n" }) 'UNKNOWN'
Write-Pass 'reject trailing newline in Get-DrlErrorCode'

$runnerCommand = Get-Command $runner
foreach ($paramName in @('Specialist', 'Deputy')) {
    $patternAttr = @($runnerCommand.Parameters[$paramName].Attributes |
        Where-Object { $_ -is [System.Management.Automation.ValidatePatternAttribute] })
    if ($patternAttr.Count -ne 1) { throw "Expected one ValidatePattern on -$paramName." }
    if (-not [regex]::IsMatch('12345', $patternAttr[0].RegexPattern)) {
        throw "-$paramName ValidatePattern rejected a valid numeric login."
    }
    if ([regex]::IsMatch("12345`n", $patternAttr[0].RegexPattern)) {
        throw "-$paramName ValidatePattern accepted a trailing newline."
    }
    $invokeParams = @{ Action = 'CheckLauncher'; $paramName = "12345`n" }
    try {
        $null = & $runner @invokeParams
        throw "-$paramName accepted a trailing newline at invocation."
    } catch [System.Management.Automation.ParameterBindingException] {
        if ($_.Exception.InnerException -isnot [System.Management.Automation.ValidationMetadataException]) { throw }
    }
}
& {
    $script:bootstrapStub = @{
        Status = 200; Revision = 'c1-u2'
        Body = @{ identity = @{ userId = "101`n" }; authzRevision = 'c1-u2'; degradedModules = @() }
    }
    function Invoke-DrlRequest($Path, $Token, $Body, $IdempotencyKey) { return $script:bootstrapStub }
    try {
        $null = Get-DrlBootstrap $admin
        throw 'Bootstrap accepted a userId with a trailing newline.'
    } catch {
        if ($_.Exception.Message -notmatch 'healthy DRL authorization snapshot') { throw }
    }

    $script:bootstrapStub = @{
        Status = 200; Revision = "c1-u2`n"
        Body = @{ identity = @{ userId = '101' }; authzRevision = "c1-u2`n"; degradedModules = @() }
    }
    try {
        $null = Get-DrlBootstrap $admin
        throw 'Bootstrap accepted an authzRevision with a trailing newline.'
    } catch {
        if ($_.Exception.Message -notmatch 'healthy DRL authorization snapshot') { throw }
    }
}
& {
    function Invoke-DrlRequest($Path, $Token, $Body, $IdempotencyKey) {
        if ($Path -clike "$authPath/tai-khoan*") {
            return @{ Status = 200; Body = @{ items = @(@{ username = '12345'; accountId = '7' }) } }
        }
        return @{ Status = 200; Body = @{ items = @(@{
            accountIds = @('7'); userId = "101`n"; staffId = '50'; employmentConfirmationRequired = $false
        }) } }
    }
    try {
        $null = Get-DrlPersona '12345' 'cv_ctsv' $admin $false
        throw 'Persona lookup accepted a userId with a trailing newline.'
    } catch {
        if ($_.Exception.Message -notmatch 'no unique eligible CTSV staff identity') { throw }
    }
}
Write-Pass 'reject trailing newlines across parameter and API regex anchors'

& {
    $snapshot = @{
        identity = @{ userId = '101' }; authzRevision = 'c1-u2'
        platformPermissions = @('ctsv.roles.manage')
        authFunctions = @('ctsv.access')
    }
    function Invoke-DrlRequest($Path, $Token) {
        Assert-Equal $Path $bootstrapPath
        return @{ Status = 200; Revision = 'c1-u2'; Body = $snapshot }
    }
    function Assert-MissingPermission([string]$Permission, [scriptblock]$Run) {
        try {
            $null = & $Run
        } catch {
            if (-not $_.Exception.Message.Contains($Permission)) { throw }
            return
        }
        throw "Admin bootstrap accepted a missing $Permission."
    }

    Assert-Equal (Get-DrlAdminBootstrap $admin).identity.userId '101'
    Write-Pass 'admin Check without a selected persona needs no account lookup rights'

    $snapshot.platformPermissions += 'ctsv.users.manage'
    Assert-MissingPermission 'auth.accounts.manage' { Get-DrlAdminBootstrap $admin -Deputy '67890' }
    Write-Pass 'require auth.accounts.manage for a selected persona'

    $snapshot.authFunctions += 'auth.accounts.manage'
    Assert-Equal (Get-DrlAdminBootstrap $admin -Specialist '12345' -Deputy '67890').identity.userId '101'
    Write-Pass 'allow both personas without auth.rbac.read'

    $snapshot.platformPermissions = @('ctsv.roles.manage')
    Assert-MissingPermission 'ctsv.users.manage' { Get-DrlAdminBootstrap $admin -Specialist '12345' }
    Write-Pass 'require ctsv.users.manage for matching persona accountIds'

    $snapshot.platformPermissions = @('ctsv.users.manage')
    Assert-MissingPermission 'ctsv.roles.manage' { Get-DrlAdminBootstrap $admin }
    Assert-MissingPermission 'ctsv.roles.manage' { Get-DrlAdminBootstrap $admin -Deputy '67890' }
    Write-Pass 'require ctsv.roles.manage with or without a selected persona'
}

Write-Output "DRL DEV runner: $script:passed passed, 0 failed, 0 skipped (AUTHZ API STUB)."
