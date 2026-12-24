#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('Check', 'Apply', 'CheckLauncher', 'CheckSync', 'Sync')][string]$Action = 'Check',
    [ValidatePattern('^[0-9]{1,20}\z')][string]$Specialist,
    [ValidatePattern('^[0-9]{1,20}\z')][string]$Deputy,
    [switch]$ConfirmSpecialistEmployment,
    [PSCredential[]]$PersonaCredential = @()
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$authPath = '/api/xac-thuc'
$bootstrapPath = '/api/ctsv/nen-tang/toi/quyen-han'
$adminPath = '/api/ctsv/nen-tang/quan-tri/phan-quyen'
$grantPath = "$adminPath/cap-quyen"

function Invoke-DrlRequest($Path, $Token, $Body, $IdempotencyKey, $Session, [switch]$Logout) {
    $params = @{
        Uri = "$backendOrigin$Path"; Method = 'GET'; TimeoutSec = 15; MaximumRedirection = 0
        SkipHttpErrorCheck = $true; NoProxy = $true; Headers = @{ Accept = 'application/json'; Origin = $frontendOrigin }
        Verbose = $false; Debug = $false
    }
    if ($Session) { $params.WebSession = $Session }
    if ($Token) { $params.Authentication = 'Bearer'; $params.Token = $Token }
    if ($Body -or $Logout) {
        $params.Method = 'POST'
        $params.Headers['X-CSRF-Protection'] = '1'
    }
    if ($Body) {
        $params.Body = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $Body -Depth 8 -Compress))
        $params.ContentType = 'application/json'
    }
    if ($IdempotencyKey) { $params.Headers['Idempotency-Key'] = $IdempotencyKey }

    try {
        $response = Invoke-WebRequest @params
    } catch {
        # Do not expose request data or full HTTP exception messages, especially on login.
        return $null
    }
    $parsed = $null
    if ($response.Content -and $response.Headers['Content-Type'] -match 'json') {
        try {
            $content = $response.Content
            if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
            $parsed = ConvertFrom-Json -InputObject $content -AsHashtable
        } catch {
            $parsed = $null # Retain a definite HTTP status even if the body cannot be decoded.
        }
    }
    return @{
        Status = [int]$response.StatusCode
        Revision = [string]($response.Headers['X-Authz-Revision'] | Select-Object -First 1)
        Replayed = [string]($response.Headers['Idempotency-Replayed'] | Select-Object -First 1)
        Body = $parsed
    }
}

function Get-DrlErrorCode($Body) {
    if ($Body -is [System.Collections.IDictionary]) {
        # DRL and AUTHZ return errorCode. Auth still uses code.
        $code = $Body['errorCode'] ?? $Body['code']
        if ($code -is [string] -and $code -cmatch '^[A-Z][A-Z0-9_]{0,63}\z') { return $code }
    }
    return 'UNKNOWN'
}

function Get-DrlResponse($Result, [string]$Step) {
    if ($null -eq $Result) { throw "$Step failed (no usable HTTPS response)." }
    if ($Result.Status -ne 200 -or $null -eq $Result.Body) {
        $code = Get-DrlErrorCode $Result.Body
        throw "$Step failed (HTTP $($Result.Status), $code)."
    }
    return $Result.Body
}

function Open-DrlSession([PSCredential]$Credential, $Session) {
    $body = Get-DrlResponse (Invoke-DrlRequest "$authPath/dang-nhap" -Session $Session -Body @{
        username = $Credential.UserName; password = $Credential.GetNetworkCredential().Password
    }) 'DEV login'
    if (-not $body['accessToken']) { throw 'DEV login returned no access token.' }
    return ConvertTo-SecureString $body['accessToken'] -AsPlainText
}

function Get-DrlBootstrap($Token) {
    $response = Invoke-DrlRequest $bootstrapPath $Token
    $body = Get-DrlResponse $response 'Foundation bootstrap'
    if ($body.identity.userId -cnotmatch '^[1-9][0-9]*\z' -or $body.authzRevision -cne $response.Revision -or
        $response.Revision -cnotmatch '^c[0-9]+-u[0-9]+\z' -or 'DRL' -cin $body['degradedModules']) {
        throw 'Foundation bootstrap did not return a healthy DRL authorization snapshot.'
    }
    return $body
}

function Get-DrlInitialSyncKey {
    # CheckLauncher has already verified the checkout, SQL instance, owner and marker.
    $query = 'SET NOCOUNT ON; SELECT CONVERT(varchar(36),database_guid) FROM sys.database_recovery_status WHERE database_id=DB_ID()'
    $line = & sqlcmd.exe -S "tcp:127.0.0.1,$sqlPort" -d ctsv_dev -E -C -b -r 1 -h -1 -W -Q $query
    if ($LASTEXITCODE -ne 0 -or -not [guid]::TryParse((($line -join '').Trim()), [ref]([guid]::Empty))) {
        throw 'Cannot verify the DEV database identity.'
    }
    $database = [guid](($line -join '').Trim())
    $path = Join-Path $devHome "drl-initial-sync-$database.key"
    if (-not (Test-Path -LiteralPath $path)) {
        $stream = [IO.File]::Open($path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
        try { $stream.Write([Text.Encoding]::ASCII.GetBytes([guid]::NewGuid().ToString())) }
        finally { $stream.Dispose() }
    }
    $key = [IO.File]::ReadAllText($path)
    if ($key -cnotmatch '^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}\z') {
        throw 'Unexpected initial SYNC key. Reconcile the group before continuing.'
    }
    return $key
}

function Invoke-DrlInitialSync($Token, [switch]$Start) {
    $path = '/api/ctsv/nen-tang/quan-tri/dong-bo'
    $overview = Get-DrlResponse (Invoke-DrlRequest "$path/tong-quan" $Token) 'SYNC overview'
    $source = $overview.source
    if (-not $source.configured -or -not $source.active -or $source.sourceCode -cne 'DEV-SIS-SYNC') {
        throw 'Expected an active DEV-SIS-SYNC source.'
    }
    $ready = $overview.readiness
    if ($overview.activeGroups.Count -eq 0 -and (-not $overview.latestGroup -or $overview.latestGroup.status -ceq 'SUCCESS') -and
        $ready.totalCount -eq 27 -and $ready.readyCount -eq 27 -and $ready.errorCount -eq 0 -and
        $ready.dirtyCount -eq 0 -and $ready.runningCount -eq 0 -and $ready.missingCount -eq 0 -and
        $ready.epochConsistent -and $ready.sourceEpoch) {
        return 'SYNC READY 27/27'
    }
    if (-not $Start -or $overview.activeGroups.Count -or $overview.latestGroup -or
        $ready.totalCount -ne 27 -or $ready.missingCount -ne 27 -or $ready.readyCount -or
        $ready.runningCount -or $ready.dirtyCount -or $ready.errorCount) {
        throw 'SYNC not ready. Inspect the current group in /quan-tri/dong-bo.'
    }
    $body = @{ scope = 'ALL'; reason = 'DEV DRL: initial SIS synchronization' }
    $response = Invoke-DrlRequest "$path/goi" $Token $body (Get-DrlInitialSyncKey)
    if ($null -eq $response -or $response.Status -ne 202 -or -not $response.Body -or
        $response.Body.scope -cne 'ALL' -or -not [guid]::TryParse($response.Body.groupId, [ref]([guid]::Empty))) {
        throw 'SYNC dispatch not confirmed. Run CheckSync and inspect /quan-tri/dong-bo before retrying.'
    }
    return "SYNC ACCEPTED $($response.Body.groupId). Run CheckSync before preparing rounds."
}

function Get-DrlAdminBootstrap($Token, [string]$Specialist, [string]$Deputy) {
    $body = Get-DrlBootstrap $Token
    if ('ctsv.roles.manage' -cnotin $body['platformPermissions']) {
        throw 'dev.admin requires ctsv.roles.manage. Bootstrap AUTHZ-08 first.'
    }
    if (-not $Specialist -and -not $Deputy) { return $body }
    if ('ctsv.users.manage' -cnotin $body['platformPermissions']) {
        throw 'dev.admin requires ctsv.users.manage to match accountIds in the AUTHZ recipient picker.'
    }
    if ('auth.accounts.manage' -cnotin $body['authFunctions']) {
        throw 'dev.admin requires auth.accounts.manage to look up Auth accounts.'
    }
    return $body
}

function Get-DrlPersona([string]$Username, [string]$RoleCode, $AdminToken, [bool]$ConfirmEmployment) {
    $accounts = Get-DrlResponse (Invoke-DrlRequest "$authPath/tai-khoan?q=$Username&active=true&size=100" $AdminToken) 'Auth account lookup'
    $match = @($accounts.items | Where-Object username -CEQ $Username)
    if ($match.Count -ne 1) { throw "Expected one active DEV login for $RoleCode/DRL." }

    $picker = "$adminPath/nguoi-dung?keyword=$Username&roleCode=$RoleCode&moduleCode=DRL&size=100"
    $directory = Get-DrlResponse (Invoke-DrlRequest $picker $AdminToken) 'AUTHZ recipient picker'
    $eligible = @($directory.items | Where-Object { $match[0].accountId -cin $_['accountIds'] })
    if ($eligible.Count -ne 1 -or $eligible[0].userId -cnotmatch '^[1-9][0-9]*\z' -or -not $eligible[0].staffId) {
        throw "No unique eligible CTSV staff identity for $RoleCode/DRL."
    }
    return @{
        Username = $Username; RoleCode = $RoleCode; UserId = $eligible[0].userId
        ConfirmationRequired = $eligible[0].employmentConfirmationRequired; ConfirmEmployment = $ConfirmEmployment
    }
}

function Get-DrlSeedGrant($Persona, $AdminToken) {
    $query = "$($grantPath)?userId=$($Persona.UserId)&roleCode=$($Persona.RoleCode)&moduleCode=DRL"
    $active = Get-DrlResponse (Invoke-DrlRequest "$query&status=ACTIVE&size=2" $AdminToken) 'ACTIVE grant lookup'
    $scheduled = Get-DrlResponse (Invoke-DrlRequest "$query&status=SCHEDULED&size=2" $AdminToken) 'SCHEDULED grant lookup'
    if ($scheduled.items.Count -gt 0 -or $active.items.Count -gt 1 -or
        ($active.items.Count -eq 1 -and $null -ne $active.items[0].effectiveTo)) {
        throw "DEV grant conflict for $($Persona.RoleCode)/DRL. Review the grant interval in AUTHZ."
    }
    if ($active.items.Count -eq 1) { return $active.items[0] }
}

function Set-DrlSeedGrant($Persona, $AdminToken, $Existing, [switch]$Apply) {
    if ($Existing) {
        return @{ GrantId = $Existing.grantId; Outcome = 'REUSED'; DeniedCount = $Existing.deniedCount }
    }
    if (-not $Apply) { return @{ Outcome = 'MISSING'; GrantId = '-'; DeniedCount = 0 } }
    $request = @{
        userId = $Persona.UserId; roleCode = $Persona.RoleCode; moduleCode = 'DRL'
        effectiveFrom = [DateTimeOffset]::UtcNow.AddSeconds(-5).ToString('o'); effectiveTo = $null
        deniedPermissionCodes = @(); confirmEmployment = $Persona.ConfirmEmployment
        reason = 'DRL-101.5 DEV: cap vai tro nghiep vu DRL da duyet'
    }
    $response = Invoke-DrlRequest $grantPath $AdminToken $request ([guid]::NewGuid().ToString())
    $saved = Get-DrlSeedGrant $Persona $AdminToken
    if ($null -ne $response -and $response.Status -in @(200, 201)) {
        if (-not $saved -or -not $response.Body -or $response.Body['grantId'] -cne $saved.grantId) {
            throw 'AUTHZ grant POST could not be reconciled with the grant lookup.'
        }
        $outcome = if ($response.Status -eq 201) { 'CREATED' } else { 'REUSED' }
    } elseif ($null -eq $response -and $saved) {
        $outcome = 'FOUND_AFTER_POST'
    } else {
        $step = if ($saved) { 'AUTHZ grant POST (read-back found an existing grant)' }
        else { 'AUTHZ grant POST (read-back found no grant)' }
        $null = Get-DrlResponse $response $step
        throw 'AUTHZ grant POST could not be reconciled with the grant lookup.'
    }
    return @{ GrantId = $saved.grantId; Outcome = $outcome; DeniedCount = $saved.deniedCount }
}

if ($Action -eq 'Apply' -and (-not $Specialist -or -not $Deputy -or $Specialist -ceq $Deputy)) {
    throw 'Apply requires two distinct approved DEV logins: -Specialist and -Deputy.'
}
foreach ($credential in $PersonaCredential) {
    if (-not $credential.UserName -or $credential.UserName -cnotin @($Specialist, $Deputy)) {
        throw 'Persona credentials must match a selected DEV login.'
    }
}

$devHome = Get-DevHome $root
$config = Read-DevConfig $devHome
if ($config.Root -ne $root) { throw 'DEV checkout root mismatch.' }
$backendOrigin = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
$frontendOrigin = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
$processesPath = Join-Path $devHome 'processes.json'
if (-not (Test-Path -LiteralPath $processesPath)) {
    throw 'Start this checkout with .\dev.ps1 start before running the DRL runner.'
}
$state = Get-Content -LiteralPath $processesPath -Raw | ConvertFrom-Json -AsHashtable
if (-not $state -or -not $state['Backend'] -or -not (Test-DevProcessIdentity $state['Backend'] (Get-DevProcess $state['Backend'].Pid))) {
    throw 'Start this checkout with .\dev.ps1 start before running the DRL runner.'
}
$buildHashPath = Join-Path $devHome 'build-source.sha256'
if (-not (Test-Path -LiteralPath $buildHashPath)) {
    throw 'DEV build metadata is missing or stale. Run .\dev.ps1 build and restart the launcher.'
}
if (([string](Get-Content -LiteralPath $buildHashPath -Raw)).Trim() -ne (Get-DevSourceHash $root)) {
    throw 'DEV build is stale. Restart the launcher after .\dev.ps1 build.'
}
$sqlPort = Set-DevRuntimePaths $devHome $config
$jdbc = Get-DevJdbcUrl $sqlPort
$listeners = @(Get-NetTCPConnection -LocalAddress 127.0.0.1 -LocalPort $config.BackendPort -State Listen)
if ($listeners.Count -ne 1 -or $listeners[0].OwningProcess -ne $state.Backend.Pid -or
    -not $state.Backend.Command.Contains("--spring.datasource.url=$jdbc") -or
    -not $state.Backend.Command.Contains('--spring.profiles.active=dev') -or
    -not (Select-String -LiteralPath (Join-Path $devHome 'application-dev.properties') -SimpleMatch "spring.datasource.url=$jdbc" -Quiet)) {
    throw 'Launcher listener, profile or datasource does not match DEV2022/ctsv_dev.'
}
Invoke-DevDatabase $root $devHome check $config
$dbSnapshotPath = Join-Path $devHome 'db-check-snapshot.json'
if (-not (Test-Path -LiteralPath $dbSnapshotPath)) {
    throw 'DEV database check snapshot is missing. Run .\dev.ps1 status or check logs/db-check.log.'
}
$db = Get-Content -LiteralPath $dbSnapshotPath -Raw | ConvertFrom-Json -AsHashtable
if (-not $db -or -not $db['flyway'] -or @($db['flyway']).Count -eq 0) {
    throw 'DEV database check snapshot contains no Flyway migration records.'
}
Write-Output "DEV2022/ctsv_dev profile=dev Flyway=V$($db.flyway[-1].version) owner/marker/checksums verified"
if ($Action -eq 'CheckLauncher') { return }

$adminSession = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
$adminToken = $null
try {
    $password = ConvertTo-SecureString (Open-DevSecret $config.Accounts.admin.Password) -AsPlainText
    try {
        $adminToken = Open-DrlSession ([PSCredential]::new($config.Accounts.admin.Username, $password)) $adminSession
    } finally { $password.Dispose() }
    if ($Action -in @('CheckSync', 'Sync')) {
        Invoke-DrlInitialSync $adminToken -Start:($Action -eq 'Sync')
        return
    }
    $adminBootstrap = Get-DrlAdminBootstrap $adminToken $Specialist $Deputy
    $adminDrl = @($adminBootstrap.managementPermissions['DRL'] | Where-Object { $_ })
    Write-Output "REAL Foundation bootstrap admin revision=$($adminBootstrap.authzRevision) DRL-management=$($adminDrl.Count)"

    $personas = @()
    if ($Specialist) { $personas += Get-DrlPersona $Specialist 'cv_ctsv' $adminToken $ConfirmSpecialistEmployment.IsPresent }
    if ($Deputy) { $personas += Get-DrlPersona $Deputy 'pho_truong_phong' $adminToken $false }
    if ($personas.Count -eq 2 -and $personas[0].UserId -ceq $personas[1].UserId) { throw 'Use two different DEV staff identities.' }
    foreach ($persona in $personas) {
        $persona.Existing = Get-DrlSeedGrant $persona $adminToken
        if ($Action -eq 'Apply' -and -not $persona.Existing -and $persona.ConfirmationRequired -and -not $persona.ConfirmEmployment) {
            throw 'The recipient picker requires confirmation of current CTSV employment. Verify this before using -ConfirmSpecialistEmployment.'
        }
    }
    foreach ($persona in $personas) {
        $grant = Set-DrlSeedGrant $persona $adminToken $persona.Existing -Apply:($Action -eq 'Apply')
        $view = Get-DrlResponse (Invoke-DrlRequest "$adminPath/nguoi-dung/$($persona.UserId)/hieu-luc" $adminToken) 'AUTHZ effective permissions'
        $effective = $view.managementPermissions['DRL'] -join ','
        Write-Output "REAL AUTHZ $($persona.RoleCode)/DRL $($grant.Outcome) DENY=$($grant.DeniedCount) user-effective=$effective"
    }
    foreach ($credential in $PersonaCredential) {
        $persona = $personas | Where-Object Username -CEQ $credential.UserName
        $session = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
        $token = $null
        try {
            $token = Open-DrlSession $credential $session
            $snapshot = Get-DrlBootstrap $token
            if ($snapshot.identity.userId -cne $persona.UserId) { throw 'Authenticated persona identity mismatch.' }
            $effective = $snapshot.managementPermissions['DRL'] -join ','
            Write-Output "REAL Foundation bootstrap $($persona.RoleCode)/DRL revision=$($snapshot.authzRevision) user-effective=$effective"
        } finally {
            if ($token) { $null = Invoke-DrlRequest "$authPath/dang-xuat" -Session $session -Logout; $token.Dispose() }
        }
    }
} finally {
    if ($adminToken) { $null = Invoke-DrlRequest "$authPath/dang-xuat" -Session $adminSession -Logout; $adminToken.Dispose() }
}
