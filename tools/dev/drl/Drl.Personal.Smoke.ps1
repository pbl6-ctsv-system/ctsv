#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('Check', 'Sync', 'Prepare', 'Browser')][string]$Action = 'Check'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$devHome = Get-DevHome $root
$config = Read-DevConfig $devHome
$backendOrigin = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
$frontendOrigin = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
$outputDirectory = Join-Path $root 'target/drl-108-dev-real'
$privatePath = Join-Path $devHome 'drl-personal-smoke.dpapi.json'
$syncPath = '/api/ctsv/nen-tang/quan-tri/dong-bo'
$usersPath = '/api/ctsv/nen-tang/quan-tri/nguoi-dung'
$session = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
$adminToken = $null

function Save-DrlPersonalPrivate($Value) {
    $temporary = "$privatePath.tmp"
    [IO.File]::WriteAllText($temporary, (ConvertTo-Json -InputObject $Value -Depth 12), [Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temporary -Destination $privatePath -Force
}

function Write-DrlPersonalEvidence([string]$Name, $Value) {
    if (-not (Test-Path -LiteralPath $outputDirectory)) {
        New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
    }
    [IO.File]::WriteAllText((Join-Path $outputDirectory $Name), (ConvertTo-Json -InputObject $Value -Depth 10), [Text.UTF8Encoding]::new($false))
}

function Invoke-DrlPersonalHttp([string]$Path, [string]$Method = 'GET', $Body = $null, [string]$Key = '') {
    $parameters = @{
        Uri = "$backendOrigin$Path"; Method = $Method; WebSession = $session
        MaximumRedirection = 0; TimeoutSec = 45; SkipHttpErrorCheck = $true; NoProxy = $true
        Headers = @{ Accept = 'application/json'; Origin = $frontendOrigin }
        Verbose = $false; Debug = $false
    }
    if ($adminToken) { $parameters.Authentication = 'Bearer'; $parameters.Token = $adminToken }
    if ($Method -ne 'GET') { $parameters.Headers['X-CSRF-Protection'] = '1' }
    if ($Key) { $parameters.Headers['Idempotency-Key'] = $Key }
    if ($null -ne $Body) {
        $parameters.ContentType = 'application/json'
        $parameters.Body = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $Body -Depth 10 -Compress))
    }
    try { $response = Invoke-WebRequest @parameters } catch { throw 'DEV HTTPS request did not return a response. Re-run Check before recovering the recorded request.' }
    $bodyValue = $null
    if ($response.Content) {
        try {
            $content = if ($response.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($response.Content) } else { $response.Content }
            $bodyValue = ConvertFrom-Json -InputObject $content -AsHashtable
        } catch { throw "DEV HTTPS response is not usable JSON (HTTP $([int]$response.StatusCode))." }
    }
    if ([int]$response.StatusCode -notin @(200, 201, 202, 204)) {
        $code = if ($bodyValue) { $bodyValue['errorCode'] ?? $bodyValue['code'] } else { 'UNKNOWN' }
        if ($code -cnotmatch '^[A-Z][A-Z0-9_]{0,63}$') { $code = 'UNKNOWN' }
        throw "DEV HTTPS operation rejected (HTTP $([int]$response.StatusCode), $code)."
    }
    return $bodyValue
}

function Get-DrlPersonalOverview {
    $overview = Invoke-DrlPersonalHttp "$syncPath/tong-quan"
    if (-not $overview['source']['configured'] -or $overview['source']['sourceCode'] -cne 'DEV-SIS-SYNC') {
        throw 'The canonical DEV SIS source is not configured.'
    }
    return $overview
}

function Get-DrlPersonalSyncEvidence($Overview, $Group = $null) {
    $readiness = $Overview['readiness']
    $value = [ordered]@{
        instance = 'DEV2022'; database = 'ctsv_dev'; sourceCode = 'DEV-SIS-SYNC'
        capturedAt = [datetime]::UtcNow.ToString('o'); sourceEpoch = $readiness['sourceEpoch']
        totalCount = $readiness['totalCount']; readyCount = $readiness['readyCount']
        dirtyCount = $readiness['dirtyCount']; missingCount = $readiness['missingCount']
        runningCount = $readiness['runningCount']; errorCount = $readiness['errorCount']
        epochConsistent = $readiness['epochConsistent']
        resources = @($Overview['resources'] | ForEach-Object {
            [ordered]@{ resource = $_['resource']; status = $_['status']; dirty = $_['dirty']; readEligible = $_['readEligible']; checkpoint = $_['checkpoint'] }
        })
    }
    if ($Group) {
        $value['groupId'] = $Group['groupId']; $value['groupStatus'] = $Group['status']; $value['scope'] = $Group['scope']
        $value['summary'] = $Group['summary']
        $value['items'] = @($Group['items'] | ForEach-Object { [ordered]@{resource = $_['resource']; status = $_['status']; errorCode = $_['errorCode']; processedRows = $_['processedRows']} })
    }
    return $value
}

function Invoke-DrlPersonalSync($Private) {
    $overview = Get-DrlPersonalOverview
    $saved = $Private['sync']
    if (-not $saved) {
        if (@($overview['activeGroups']).Count -gt 0) { throw 'Another synchronization group is active. Check its result before starting this smoke group.' }
        $requestId = [guid]::NewGuid().ToString()
        $saved = @{ requestId = $requestId; reason = "Smoke DEV REAL DRL-108, all resources, request $requestId"; groupId = $null; state = 'PLANNED' }
        $Private['sync'] = $saved
        Save-DrlPersonalPrivate $Private
    }
    if (-not $saved['groupId']) {
        # Recover a lost response by first checking the groups visible in the overview.
        foreach ($candidate in @($overview['activeGroups']) + @($overview['latestGroup'])) {
            if (-not $candidate) { continue }
            $candidateDetail = Invoke-DrlPersonalHttp "$syncPath/goi/$($candidate['groupId'])"
            if ($candidateDetail['reason'] -ceq $saved['reason']) { $saved['groupId'] = $candidateDetail['groupId']; break }
        }
        if (-not $saved['groupId']) {
            $accepted = Invoke-DrlPersonalHttp "$syncPath/goi" 'POST' @{scope = 'ALL'; reason = $saved['reason']} $saved['requestId']
            $saved['groupId'] = $accepted['groupId']
        }
        $saved['state'] = 'ACCEPTED'
        Save-DrlPersonalPrivate $Private
    }
    $until = [datetime]::UtcNow.AddMinutes(20)
    do {
        $group = Invoke-DrlPersonalHttp "$syncPath/goi/$($saved['groupId'])"
        if ($group['status'] -notin @('PENDING', 'RUNNING')) { break }
        Start-Sleep -Seconds 2
    } while ([datetime]::UtcNow -lt $until)
    $saved['state'] = $group['status']
    Save-DrlPersonalPrivate $Private
    $overview = Get-DrlPersonalOverview
    Write-DrlPersonalEvidence 'sync.json' (Get-DrlPersonalSyncEvidence $overview $group)
    if ($group['status'] -cne 'SUCCESS' -or $group['scope'] -cne 'ALL' -or $group['summary']['total'] -ne 27 -or $group['summary']['succeeded'] -ne 27 -or
        $overview['readiness']['readyCount'] -ne 27 -or -not $overview['readiness']['epochConsistent']) {
        throw 'The recorded ALL synchronization group did not reach SUCCESS 27/27. Inspect sanitized sync.json before proceeding.'
    }
    Write-Output "SYNC SUCCESS 27/27 group=$($saved['groupId']) epoch=$($overview['readiness']['sourceEpoch'])"
}

function Find-DrlPersonalProfile([string]$ProfileId, [string]$ClassId) {
    $page = 0
    do {
        $result = Invoke-DrlPersonalHttp "$usersPath`?tab=student&classId=$ClassId&page=$page&size=100"
        $found = @($result['items'] | Where-Object { $_['profileId'] -ceq $ProfileId })
        if ($found.Count -eq 1) { return $found[0] }
        $page++
    } while ($result['page']['hasNext'])
    throw "Expected student profile $ProfileId was not returned by the authorized directory."
}

function Invoke-DrlPersonalPrepare($Private) {
    $overview = Get-DrlPersonalOverview
    if ($overview['readiness']['readyCount'] -ne 27 -or $overview['readiness']['dirtyCount'] -ne 0 -or
        $overview['readiness']['runningCount'] -ne 0 -or @($overview['activeGroups']).Count -ne 0 -or
        -not $overview['readiness']['epochConsistent'] -or -not $Private['sync'] -or $Private['sync']['state'] -cne 'SUCCESS') {
        throw 'Run the recorded ALL synchronization successfully before provisioning the minimum student access.'
    }
    $targets = @(@{key='studentA'; profileId='72'; ballotId='13969'; sourceClassId='12'}, @{key='studentB'; profileId='2'; ballotId='13930'; sourceClassId='2'})
    foreach ($target in $targets) {
        $record = $Private['profiles'][$target['key']]
        $profile = Find-DrlPersonalProfile $target['profileId'] $target['sourceClassId']
        if (-not $record) {
            if ($profile.ContainsKey('accountId')) { throw "Profile $($target['profileId']) already has an account outside this smoke ledger. Keep it unchanged and review access." }
            if ('create' -cnotin $profile['allowedActions'] -or -not $profile['sourcePresent']) { throw "Profile $($target['profileId']) cannot be provisioned from the current source." }
            $newPassword = 'Drl108!aA1' + [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
            $record = @{ profileId=$target['profileId']; ballotId=$target['ballotId']; requestId=[guid]::NewGuid().ToString(); passwordProtected=(Protect-DevSecret $newPassword); reason='Prepare minimum student access for DEV REAL DRL-108'; state='PLANNED'; accountId=$null; username=$null }
            $newPassword = $null
            $Private['profiles'][$target['key']] = $record
            Save-DrlPersonalPrivate $Private
        }
        if ($record['profileId'] -cne $target['profileId'] -or $record['ballotId'] -cne $target['ballotId']) { throw 'The private smoke ledger does not match the approved profile scope.' }
        if (-not $record['accountId']) {
            # The same request and key replay the official receipt if an earlier response was lost.
            $password = Open-DevSecret $record['passwordProtected']
            try {
                $created = Invoke-DrlPersonalHttp "$usersPath/tai-khoan" 'POST' @{tab='student'; profileId=$record['profileId']; email=$null; initialPassword=$password; reason=$record['reason']} $record['requestId']
            } finally { $password = $null }
            $record['accountId'] = $created['accountId']
            $record['username'] = $created['username']
            $record['state'] = 'CREATED'
            Save-DrlPersonalPrivate $Private
        }
        $account = Invoke-DrlPersonalHttp "$usersPath/tai-khoan/$($record['accountId'])"
        $linked = @($account['profiles'] | Where-Object { $_['profileId'] -ceq $record['profileId'] -and $_['profileType'] -ceq 'student' -and $_['authVerified'] -and $_['identityLinked'] })
        if ($account['status'] -cne 'ACTIVE' -or $linked.Count -ne 1 -or $account['username'] -cne $record['username']) { throw 'Provisioned account did not retain the verified active student link.' }
        Write-Output "Student access READY profileId=$($record['profileId']) ballotId=$($record['ballotId'])"
    }
    Write-DrlPersonalEvidence 'accounts.json' @{ capturedAt=[datetime]::UtcNow.ToString('o'); profiles=@($Private['profiles'].Values | ForEach-Object { @{profileId=$_['profileId']; ballotId=$_['ballotId']; state=$_['state']} }) }
}

function Invoke-DrlPersonalBrowser($Private) {
    $overview = Get-DrlPersonalOverview
    if ($overview['readiness']['readyCount'] -ne 27 -or $overview['readiness']['dirtyCount'] -ne 0 -or
        $overview['readiness']['runningCount'] -ne 0 -or @($overview['activeGroups']).Count -ne 0 -or -not $overview['readiness']['epochConsistent'] -or
        -not $Private['sync'] -or $Private['sync']['state'] -cne 'SUCCESS') { throw 'Run the recorded ALL synchronization successfully before the REAL browser smoke.' }
    $students = @()
    $passwords = @{}
    foreach ($key in @('studentA', 'studentB')) {
        $record = $Private['profiles'][$key]
        if (-not $record -or $record['state'] -cne 'CREATED') { throw 'Run Prepare before the browser smoke.' }
        $students += @{key=$key; username=$record['username']; studentId=$record['profileId']; ballotId=$record['ballotId']}
        $passwords[$key] = Open-DevSecret $record['passwordProtected']
    }
    $passwords['denied'] = Open-DevSecret $config.Accounts.specialist.Password
    $manifestPath = Join-Path $devHome 'drl-personal-smoke-manifest.json'
    $manifest = @{origin=$frontendOrigin; backendOrigin=$backendOrigin; verifiedDatabase=@{instance='DEV2022';database='ctsv_dev';roundStatus='OPEN'};roundId='10002';roundCode='DRL-2510-01';students=$students;denied=@{key='denied';username=$config.Accounts.specialist.Username};outputDir=$outputDirectory}
    [IO.File]::WriteAllText($manifestPath, (ConvertTo-Json -InputObject $manifest -Depth 10), [Text.UTF8Encoding]::new($false))
    $savedEnvironment = @{}
    foreach ($name in @('CTSV_DRL_DEV_MANIFEST','CTSV_DRL_DEV_PASSWORDS','NODE_EXTRA_CA_CERTS')) { $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name,'Process') }
    try {
        $env:CTSV_DRL_DEV_MANIFEST = $manifestPath
        $env:CTSV_DRL_DEV_PASSWORDS = ConvertTo-Json -InputObject $passwords -Compress
        $env:NODE_EXTRA_CA_CERTS = Join-Path $devHome 'https-cert.pem'
        Push-Location (Join-Path $root 'frontend')
        try { & node 'e2e/drl/personal-dev.mjs'; $browserExit = $LASTEXITCODE } finally { Pop-Location }
        if ($browserExit -ne 0) { throw 'The REAL browser smoke failed. Inspect its sanitized result before another write.' }
    } finally {
        foreach ($name in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($name,$savedEnvironment[$name],'Process') }
        $passwords.Clear()
    }
}

try {
    & (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
    if (Test-Path -LiteralPath $privatePath) { $private = Get-Content -Raw -LiteralPath $privatePath | ConvertFrom-Json -AsHashtable }
    else { $private = @{version=1;root=$root;profiles=@{};sync=$null} }
    if ($private['root'] -cne $root -or $private['version'] -ne 1) { throw 'The private smoke ledger belongs to a different checkout or version.' }
    $login = Invoke-DrlPersonalHttp '/api/xac-thuc/dang-nhap' 'POST' @{username=$config.Accounts.admin.Username;password=(Open-DevSecret $config.Accounts.admin.Password)}
    $adminToken = ConvertTo-SecureString $login['accessToken'] -AsPlainText -Force
    $login = $null
    $bootstrap = Invoke-DrlPersonalHttp '/api/ctsv/nen-tang/toi/quyen-han'
    if ('ctsv.sync.manage' -cnotin $bootstrap['platformPermissions'] -or 'ctsv.users.manage' -cnotin $bootstrap['platformPermissions']) { throw 'The canonical DEV administrator lacks required live platform permissions.' }
    switch ($Action) {
        'Check' {
            $overview = Get-DrlPersonalOverview
            Write-DrlPersonalEvidence 'check.json' (Get-DrlPersonalSyncEvidence $overview)
            Write-Output "DEV REAL check source=DEV-SIS-SYNC ready=$($overview['readiness']['readyCount'])/$($overview['readiness']['totalCount']) epochConsistent=$($overview['readiness']['epochConsistent'])"
        }
        'Sync' { Invoke-DrlPersonalSync $private }
        'Prepare' { Invoke-DrlPersonalPrepare $private }
        'Browser' { Invoke-DrlPersonalBrowser $private }
    }
} catch {
    # All failures above contain stage names, HTTP status, public error codes or approved numeric IDs.
    Write-Error $_.Exception.Message
    exit 1
} finally {
    if ($adminToken) {
        $logoutToken = $adminToken
        $adminToken = $null
        try { Invoke-DrlPersonalHttp '/api/xac-thuc/dang-xuat' 'POST' | Out-Null } catch { Write-Warning 'DEV administrator logout could not be confirmed.' }
        $logoutToken.Dispose()
    }
}
