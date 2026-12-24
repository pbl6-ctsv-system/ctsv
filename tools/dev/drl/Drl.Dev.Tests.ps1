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

& {
    & {
        function Invoke-DrlRequest { return @{ Status = 200; Body = @{ items = @() } } }
        try {
            Get-DrlPersona '000123' 'cv_ctsv' $admin $false
            throw 'Missing account accepted.'
        } catch {
            if ($_.Exception.Message -match '000123' -or $_.Exception.Message -notmatch 'cv_ctsv/DRL') { throw }
        }
    }
    Write-Pass 'identify the missing role without logging the staff login'
    $overview = @{
        source = @{ configured = $true; active = $true; sourceCode = 'DEV-SIS-SYNC' }
        activeGroups = @()
        latestGroup = @{ status = 'SUCCESS' }
        readiness = @{ totalCount = 27; readyCount = 27; runningCount = 0; dirtyCount = 0
            missingCount = 0; errorCount = 0; epochConsistent = $true; sourceEpoch = [guid]::NewGuid().ToString() }
    }
    $script:syncPosts = 0
    function Invoke-DrlRequest($Path, $Token, $Body, $IdempotencyKey) {
        if ($Path -ceq '/api/ctsv/nen-tang/quan-tri/dong-bo/tong-quan' -and -not $Body) {
            return @{ Status = 200; Body = $overview }
        }
        $script:syncPosts++
        throw 'Unexpected write to SYNC.'
    }
    Assert-Equal (Invoke-DrlInitialSync $admin -Start) 'SYNC READY 27/27'
    Write-Pass 'reuse the consistent source without dispatching another group'
    foreach ($field in @('dirtyCount', 'runningCount', 'missingCount', 'errorCount', 'epochConsistent', 'sourceEpoch', 'totalCount', 'readyCount')) {
        $old = $overview.readiness[$field]
        $overview.readiness[$field] = if ($field -eq 'epochConsistent') { $false } elseif ($field -eq 'sourceEpoch') { $null } else { 1 }
        try {
            Invoke-DrlInitialSync $admin
            throw "Accepted invalid readiness: $field."
        } catch {
            if ($_.Exception.Message -notlike '*not ready*') { throw }
        }
        $overview.readiness[$field] = $old
        Write-Pass "reject invalid SYNC $field without dispatch"
    }
    $overview.latestGroup.status = 'PARTIAL'
    try {
        Invoke-DrlInitialSync $admin -Start
        throw 'A partial group was accepted despite a stale readable checkpoint.'
    } catch { if ($_.Exception.Message -notlike '*not ready*') { throw } }
    Write-Pass 'reject a partial group despite 27 readable checkpoints'
    $overview.latestGroup = $null
    $overview.source.sourceCode = 'OTHER'
    try {
        Invoke-DrlInitialSync $admin -Start
        throw 'Unexpected source accepted.'
    } catch { if ($_.Exception.Message -notlike '*DEV-SIS-SYNC*') { throw } }
    Assert-Equal $script:syncPosts 0
    Write-Pass 'refuse a different source before writing'

    $overview.source.sourceCode = 'DEV-SIS-SYNC'
    $overview.readiness.readyCount = 0
    $overview.readiness.missingCount = 27
    $overview.readiness.sourceEpoch = $null
    $group = [guid]::NewGuid().ToString()
    $script:lost = $false
    function Get-DrlInitialSyncKey { return '17e142a6-ad1f-4239-8e02-2f4f64537911' }
    function Invoke-DrlRequest($Path, $Token, $Body, $IdempotencyKey) {
        if ($Path -ceq '/api/ctsv/nen-tang/quan-tri/dong-bo/tong-quan' -and -not $Body) {
            return @{ Status = 200; Body = $overview }
        }
        Assert-Equal $Path '/api/ctsv/nen-tang/quan-tri/dong-bo/goi'
        Assert-Equal $Body.scope 'ALL'
        Assert-Equal $IdempotencyKey '17e142a6-ad1f-4239-8e02-2f4f64537911'
        $script:syncPosts++
        if ($script:lost) { return $null }
        return @{ Status = 202; Body = @{ groupId = $group; scope = 'ALL' } }
    }
    Assert-Equal (Invoke-DrlInitialSync $admin -Start) "SYNC ACCEPTED $group. Run CheckSync before preparing rounds."
    Assert-Equal $script:syncPosts 1
    Write-Pass 'initial ALL accepted is not reported as ready'
    $script:lost = $true
    try {
        Invoke-DrlInitialSync $admin -Start
        throw 'Accepted an unknown response.'
    } catch { if ($_.Exception.Message -notlike '*CheckSync*') { throw } }
    Assert-Equal $script:syncPosts 2
    Write-Pass 'no automatic resend after lost response'
    foreach ($state in @('RUNNING', 'FAILED')) {
        $overview.latestGroup = @{ groupId = $group; status = $state }
        $overview.activeGroups = if ($state -eq 'RUNNING') { ,@($overview.latestGroup) } else { ,@() }
        try {
            Invoke-DrlInitialSync $admin -Start
            throw 'Existing group was ignored.'
        } catch { if ($_.Exception.Message -notlike '*not ready*') { throw } }
        Assert-Equal $script:syncPosts 2
        Write-Pass "do not start a new ALL over a $state group"
    }
}

& {
    $devHome = [IO.Directory]::CreateTempSubdirectory('drl-sync-').FullName
    $sqlPort = 12345
    $script:databaseId = [guid]::NewGuid()
    function sqlcmd.exe { $script:LASTEXITCODE = 0; return $script:databaseId.ToString() }
    try {
        $key = Get-DrlInitialSyncKey
        Assert-Equal (Get-DrlInitialSyncKey) $key
        Write-Pass 'retain the original sync key after losing a response'
        $script:databaseId = [guid]::NewGuid()
        if ((Get-DrlInitialSyncKey) -ceq $key) { throw 'Reused the previous database key.' }
        Write-Pass 'isolate the initial ALL request by database GUID'
        $script:databaseId = 'not a database GUID'
        try {
            Get-DrlInitialSyncKey
            throw 'Invalid database identity was accepted.'
        } catch { if ($_.Exception.Message -notlike '*verify the DEV database identity*') { throw } }
        Write-Pass 'require a verified database identity'
    } finally {
        foreach ($file in [IO.Directory]::GetFiles($devHome, 'drl-initial-sync-*.key')) { [IO.File]::Delete($file) }
        [IO.Directory]::Delete($devHome)
    }
}

Write-Output "DRL DEV runner: $script:passed passed, 0 failed, 0 skipped (AUTHZ and SYNC APIs STUB)."
