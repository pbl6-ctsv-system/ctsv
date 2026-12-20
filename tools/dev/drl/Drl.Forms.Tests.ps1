#requires -Version 7.0
param([ValidateNotNullOrEmpty()][string]$SourceCsvDirectory)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$runner = Join-Path $PSScriptRoot 'Drl.Forms.ps1'
$script:passed = 0

function Test-Case([string]$Name, [scriptblock]$Run) {
    try { & $Run }
    catch { throw "FAIL [$Name] $($_.Exception.Message)" }
    $script:passed++
    Write-Output "PASS $Name"
}

function Assert-True([bool]$Condition) {
    if (-not $Condition) { throw 'Unexpected result.' }
}

function Assert-Rejected([scriptblock]$Run, [string]$Reason) {
    try { $null = & $Run }
    catch {
        if ($_.Exception.Message.Contains('private context')) { throw 'The runner exposed a private response field.' }
        if ($_.Exception.Message -notmatch $Reason) { throw }
        return
    }
    throw 'Expected rejection.'
}

Test-Case 'Export builds a single deterministic UTF-8 form with no database IDs' {
    $json = & $runner -Action Export
    Assert-True ($json -is [string] -and $json -ceq (& $runner -Action Export))
    Assert-True ($json -cnotmatch '[^\x00-\x7f]')
    Assert-True ($json -notmatch '"[a-zA-Z]*Id"\s*:|"formVersion"\s*:')
    $form = $json | ConvertFrom-Json -AsHashtable
    Assert-True ($form.formCode -ceq 'RL2120' -and $form.maxScore -ceq '100.0')
    Assert-True ($form.generalInstructions.StartsWith('Các nhóm I–IV'))
    Assert-True (($form.groups.maxScore -join ',') -ceq '20.0,25.0,20.0,25.0,10.0')
    $rows = $form.groups.criteria
    Assert-True ($rows.Count -eq 52 -and @($rows | Where-Object kind -CEQ 'SCORING').Count -eq 16)
    $caps = ($rows | Where-Object kind -CEQ 'SCORING').maxScore
    Assert-True (($caps -join ',') -ceq '6.0,3.0,5.0,3.0,3.0,5.0,15.0,5.0,10.0,10.0,10.0,10.0,5.0,4.0,3.0,3.0')
    $guidance = @($rows | Where-Object kind -CEQ 'GUIDANCE')
    Assert-True ($guidance.Count -eq 36)
    foreach ($row in $guidance) {
        Assert-True ($row.Contains('maxScore') -and $null -eq $row.maxScore)
    }
    Assert-True ($rows[0].criterionCode -ceq '21CH010' -and $rows[0].outlineLabel -ceq '1')
    Assert-True ($rows[1].parentCriterionCode -ceq '21CH010' -and $null -eq $rows[1].maxScore)
    Assert-True ($null -eq $rows[1].outlineLabel -and $rows[-1].displayOrder -eq 52)
    Assert-True (($form.ratingThresholds.minScore -join ',') -ceq '0.0,35.0,50.0,65.0,80.0,90.0')
}

Test-Case 'Reject changed JSON bytes before parsing or contacting the launcher' {
    function Get-FileHash($InputStream, $Algorithm) {
        $null = $InputStream.ReadByte()
        Microsoft.PowerShell.Utility\Get-FileHash -InputStream $InputStream -Algorithm $Algorithm
    }
    Assert-Rejected { & $runner -Action Export } 'JSON SHA-256 mismatch'
}

Test-Case 'An explicit missing CSV source never falls back to the template' {
    Assert-Rejected { & $runner -Action Export -SourceCsvDirectory (Join-Path $PSScriptRoot 'absent') } 'CSV source'
}

if ($PSBoundParameters.ContainsKey('SourceCsvDirectory')) {
    Test-Case 'Reject inexact CSV scores instead of rounding to match the template' {
        function ConvertFrom-Csv {
            $input | Microsoft.PowerShell.Utility\ConvertFrom-Csv | ForEach-Object {
                if ($_.PSObject.Properties['MaBieuMau']) {
                    $_.DiemToiDa = '100.01'
                }
                $_
            }
        }
        Assert-Rejected { & $runner -Action Export -SourceCsvDirectory $SourceCsvDirectory } 'CSV score'
    }
    Test-Case 'Verified CSV export matches the complete bundled JSON' {
        Assert-True ((& $runner -Action Export -SourceCsvDirectory $SourceCsvDirectory) -ceq (& $runner -Action Export))
    }
    foreach ($length in 254, 408, 9186, 153) {
        Test-Case "Reject changed bytes before parsing CSV ($length bytes)" {
            function Get-FileHash($InputStream, $Algorithm) {
                if ($InputStream.Length -eq $length) { $null = $InputStream.ReadByte() }
                Microsoft.PowerShell.Utility\Get-FileHash -InputStream $InputStream -Algorithm $Algorithm
            }
            Assert-Rejected { & $runner -Action Export -SourceCsvDirectory $SourceCsvDirectory } 'CSV SHA-256 mismatch'
        }
    }
}

$export = & $runner -Action Export
$seed = $export | ConvertFrom-Json -AsHashtable
$seed.formVersionId = '1000'
$seed.formVersion = 1
$seed.baseFormVersionId = $null
$seed.baseFormVersion = $null
foreach ($group in $seed.groups) {
    $group.groupId = [string](2000 + $group.displayOrder)
    $ids = @{}
    foreach ($row in $group.criteria) {
        $row.criterionId = [string](3000 + $row.displayOrder)
        $ids[$row.criterionCode] = $row.criterionId
    }
    foreach ($row in $group.criteria) {
        $row.parentCriterionId = if ($row.parentCriterionCode) { $ids[$row.parentCriterionCode] }
        $row.Remove('parentCriterionCode')
    }
}

# Stub the launcher's environment checks and HTTPS boundary. Do not load DEV configuration or contact SQL.
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
function Get-TestHome { $root }
function Get-TestConfig { @{ Root = $root; BackendPort = 8443; FrontendPort = 5173 } }
function Get-TestProcess { @{ Pid = 123; Created = 'fixture'; Command = "--spring.profiles.active=dev --spring.datasource.url=$(Get-DevJdbcUrl 54321)" } }
function Get-TestSourceHash { 'fixture' }
function Get-TestSqlPort { 54321 }
function Invoke-TestDb($RootPath, $HomePath, $Mode, $Config) {
    if ($Mode -ne 'check') { throw 'Unexpected database action.' }
    $fixture.checks++
}
function Get-NetTCPConnection { @{ OwningProcess = $fixture.listener } }
function Select-String { $true }
function Test-Path {
    param(
        [Parameter(Position = 0)][string]$Path,
        [string]$LiteralPath,
        [Microsoft.PowerShell.Commands.TestPathType]$PathType = 'Any'
    )
    $target = if ($PSBoundParameters.ContainsKey('LiteralPath')) { $LiteralPath } else { $Path }
    if ($target -and (Split-Path $target -Parent) -eq $root) {
        switch (Split-Path $target -Leaf) {
            'processes.json' { return $fixture.hasProcesses }
            'build-source.sha256' { return $fixture.hasBuildHash }
            'db-check-snapshot.json' { return $fixture.hasDbSnapshot }
        }
    }
    Microsoft.PowerShell.Management\Test-Path @PSBoundParameters
}
function Get-Content($LiteralPath) {
    switch (Split-Path $LiteralPath -Leaf) {
        'processes.json' { ConvertTo-Json @{ Backend = Get-TestProcess } }
        'build-source.sha256' { 'fixture' }
        'db-check-snapshot.json' { '{"flyway":[{"version":"106"}]}' }
        default { throw 'No DEV files may be read.' }
    }
}
Set-Alias Get-DevHome Get-TestHome
Set-Alias Read-DevConfig Get-TestConfig
Set-Alias Get-DevProcess Get-TestProcess
Set-Alias Get-DevSourceHash Get-TestSourceHash
Set-Alias Set-DevRuntimePaths Get-TestSqlPort
Set-Alias Invoke-DevDatabase Invoke-TestDb

$fixture = @{
    checks = 0; logins = 0; posts = 0; listener = 123; present = $false; authorized = $true; latest = 1
    losePost = $false; badReceipt = $false; detail = $seed; missingFirst = $false; replayed = 'false'
    denyLookup = $false; postError = $null; problemBytes = $false
    hasProcesses = $true; hasBuildHash = $true; hasDbSnapshot = $true
}
function Invoke-WebRequest($Uri, $Method, $Body, $Headers, $Token, $MaximumRedirection, $NoProxy) {
    if ($Uri -cnotlike 'https://127.0.0.1:8443/api/*' -or $MaximumRedirection -ne 0 -or -not $NoProxy) {
        throw 'Unsafe DEV request.'
    }
    $path = ([uri]$Uri).PathAndQuery
    $status = 200
    $response = switch ($path) {
        '/api/xac-thuc/dang-nhap' {
            $fixture.logins++
            @{ accessToken = 'stub' }
        }
        '/api/xac-thuc/dang-xuat' { @{} }
        '/api/ctsv/nen-tang/toi/quyen-han' {
            $permission = if ($fixture.authorized) { 'drl.round.manage' } else { 'drl.round.read' }
            @{ identity = @{ userId = '12'; staffId = '34' }; authzRevision = 'c2-u5'
                managementPermissions = @{ DRL = @($permission) } }
        }
        '/api/ctsv/drl/quan-ly/bieu-mau' {
            $fixture.posts++
            $posted = [Text.UTF8Encoding]::new($false, $true).GetString($Body) | ConvertFrom-Json
            if ($Method -ne 'POST' -or -not $Token -or $Headers['X-CSRF-Protection'] -ne '1' -or
                $Headers['Idempotency-Key'] -cnotmatch '^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$' -or
                $Body -isnot [byte[]] -or (ConvertTo-Json $posted -Depth 8 -Compress -EscapeHandling EscapeNonAscii) -cne $export) {
                throw 'Wrong form POST.'
            }
            if ($fixture.postError) {
                $status = 409
                @{ errorCode = $fixture.postError; detail = 'private context' }
                break
            }
            $fixture.present = $true
            if ($fixture.losePost) { throw 'Connection interrupted.' }
            $status = 201
            @{ formCode = 'RL2120'; formVersion = 1; baseFormVersionId = $null
                formVersionId = if ($fixture.badReceipt) { '999' } else { '1000' } }
        }
        '/api/ctsv/drl/quan-ly/bieu-mau/1000' { $fixture.detail }
        '/api/ctsv/drl/quan-ly/bieu-mau/999' { $fixture.detail }
        default {
            if ($path -cnotmatch '^/api/ctsv/drl/quan-ly/bieu-mau\?formCode=RL2120&page=([0-9]+)&size=1$') {
                throw 'Unexpected DEV endpoint.'
            }
            if ($fixture.denyLookup) {
                $status = 403
                @{ errorCode = 'PERMISSION_REVOKED_OR_CHANGED'; detail = 'private context' }
                break
            }
            $number = [int]$Matches[1]
            $total = if ($fixture.present) { $fixture.latest } else { 0 }
            $items = @()
            if ($total -gt 0) {
                $items = @(@{ formCode = 'RL2120'; formVersion = if ($fixture.missingFirst) { 2 } else { $total - $number }
                    formVersionId = [string](999 + $total - $number); baseFormVersionId = $null; baseFormVersion = $null })
            }
            @{ items = $items; page = @{ number = $number; size = 1; totalElements = $total; totalPages = $total } }
        }
    }
    $type = if ($status -ge 400) { 'application/problem+json' } else { 'application/json' }
    $content = ConvertTo-Json -InputObject $response -Depth 9 -Compress
    if ($status -ge 400 -and $fixture.problemBytes) { $content = [Text.Encoding]::UTF8.GetBytes($content) }
    $responseHeaders = @{ 'Content-Type' = $type; 'X-Authz-Revision' = 'c2-u5' }
    if ($status -eq 201) { $responseHeaders['Idempotency-Replayed'] = $fixture.replayed }
    return @{ StatusCode = $status; Content = $content; Headers = $responseHeaders }
}

$credential = [PSCredential]::new('12345', (ConvertTo-SecureString 'stub' -AsPlainText))
function Invoke-TestForm([string]$Mode) {
    & $runner -Action $Mode -SpecialistCredential $credential | Select-Object -Last 1
}
Test-Case 'CheckLauncher checks the database only and does not authenticate' {
    $launcherLine = & (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher | Select-Object -Last 1
    Assert-True ($launcherLine -match 'Flyway=V106' -and $fixture.checks -eq 1 -and $fixture.logins -eq 0)
}
Test-Case 'Refuse to send credentials to an unrelated listener' {
    $fixture.listener = 999
    Assert-Rejected { Invoke-TestForm Apply } 'Launcher listener'
    Assert-True ($fixture.checks -eq 1 -and $fixture.logins -eq 0 -and $fixture.posts -eq 0)
    $fixture.listener = 123
}
Test-Case 'Require an explicit specialist credential before any network access' {
    Assert-Rejected { & $runner -Action Apply } 'SpecialistCredential'
    Assert-True ($fixture.checks -eq 1 -and $fixture.logins -eq 0 -and $fixture.posts -eq 0)
}
Test-Case 'Check reports missing without POST, with one specialist login' {
    Assert-True ((Invoke-TestForm Check) -match 'MISSING')
    Assert-True ($fixture.checks -eq 2 -and $fixture.logins -eq 1 -and $fixture.posts -eq 0)
}
Test-Case 'Read permission alone cannot import' {
    $fixture.authorized = $false
    Assert-Rejected { Invoke-TestForm Apply } 'drl.round.manage'
    Assert-True ($fixture.posts -eq 0)
    $fixture.authorized = $true
}
Test-Case 'A 403 on lookup reports the permission error without exposing details or sending POST' {
    $fixture.denyLookup = $true
    Assert-Rejected { Invoke-TestForm Apply } 'HTTP 403, PERMISSION_REVOKED_OR_CHANGED'
    Assert-True ($fixture.posts -eq 0)
    $fixture.denyLookup = $false
}
Test-Case 'Apply submits the full UTF-8 tree once and reconciles the remapped detail' {
    Assert-True ((Invoke-TestForm Apply) -match 'CREATED.*1000')
    Assert-True ($fixture.posts -eq 1)
}
Test-Case 'Re-run finds v1 even when newer versions occupy the first page' {
    $fixture.latest = 101
    Assert-True ((Invoke-TestForm Apply) -match 'REUSED.*1000')
    Assert-True ($fixture.posts -eq 1)
}
Test-Case 'Do not create another form when the code exists without v1' {
    $fixture.missingFirst = $true
    Assert-Rejected { Invoke-TestForm Apply } 'mismatch at formVersion'
    Assert-True ($fixture.posts -eq 1)
    $fixture.missingFirst = $false
    $fixture.latest = 1
}
$changes = [ordered]@{
    'reordered criteria' = { $fixture.detail.groups[0].criteria[2].displayOrder = 4 }
    'different contents' = { $fixture.detail.groups[3].criteria[0].content += ' ' }
    'null versus empty' = { $fixture.detail.groups[0].criteria[1].outlineLabel = '' }
    'incorrect parent' = { $fixture.detail.groups[0].criteria[1].parentCriterionId = '3004' }
    'unknown parent' = { $fixture.detail.groups[0].criteria[1].parentCriterionId = '3050' }
    'duplicate IDs' = { $fixture.detail.groups[4].criteria[0].criterionId = '3001' }
    'wrong cap' = { $fixture.detail.groups[1].maxScore = '24.0' }
    'two decimal places in a cap' = { $fixture.detail.groups[0].criteria[0].maxScore = '6.00' }
    'missing row' = { $fixture.detail.groups[4].criteria = @($fixture.detail.groups[4].criteria[0]) }
    'wrong threshold' = { $fixture.detail.ratingThresholds[5].minScore = '89.0' }
}
foreach ($change in $changes.Keys) {
    Test-Case "Stop on $change without POST" {
        $fixture.detail = ConvertTo-Json $seed -Depth 9 | ConvertFrom-Json -AsHashtable
        & $changes[$change]
        Assert-Rejected { Invoke-TestForm Apply } 'mismatch'
        Assert-True ($fixture.posts -eq 1)
    }
}
$fixture.detail = $seed
Test-Case 'A lost POST response requires read-back and never triggers automatic resubmission' {
    $fixture.present = $false
    $fixture.losePost = $true
    Assert-Rejected { Invoke-TestForm Apply } 'unknown outcome'
    Assert-True ((Invoke-TestForm Check) -match 'REUSED.*1000')
    Assert-True ($fixture.posts -eq 2)
    $fixture.losePost = $false
}
Test-Case 'Contradictory receipt and detail IDs must fail' {
    $fixture.present = $false
    $fixture.badReceipt = $true
    Assert-Rejected { Invoke-TestForm Apply } 'mismatch in detail ID'
    Assert-True ($fixture.posts -eq 3)
    $fixture.badReceipt = $false
}
Test-Case 'HTTP 201 replay must not be reported as a fresh creation' {
    $fixture.present = $false
    $fixture.replayed = 'true'
    Assert-True ((Invoke-TestForm Apply) -match 'REUSED.*1000')
    Assert-True ($fixture.posts -eq 4)
}
foreach ($problem in @(
    @{ code = 'IDEMPOTENCY_IN_PROGRESS'; bytes = $false; expected = 'IDEMPOTENCY_IN_PROGRESS' }
    @{ code = 'DRL_FORM_CODE_EXISTS'; bytes = $true; expected = 'DRL_FORM_CODE_EXISTS' }
    @{ code = "INVALID`nprivate context"; bytes = $false; expected = 'UNKNOWN' }
)) {
    Test-Case "POST 409 reports only $($problem.expected) without retry (UTF-8 bytes=$($problem.bytes))" {
        $fixture.present = $false
        $fixture.postError = $problem.code
        $fixture.problemBytes = $problem.bytes
        $postsBefore = $fixture.posts
        Assert-Rejected { Invoke-TestForm Apply } "HTTP 409, $($problem.expected)\)"
        Assert-True ($fixture.posts -eq $postsBefore + 1)
    }
}
Test-Case 'CheckLauncher reports a clear error when processes.json is missing' {
    $fixture.hasProcesses = $false
    try {
        Assert-Rejected { & (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher } 'dev\.ps1 start'
    } finally { $fixture.hasProcesses = $true }
}
Test-Case 'CheckLauncher reports a clear error when build-source.sha256 is missing' {
    $fixture.hasBuildHash = $false
    try {
        Assert-Rejected { & (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher } 'DEV build metadata is missing'
    } finally { $fixture.hasBuildHash = $true }
}
Test-Case 'CheckLauncher reports a clear error when db-check-snapshot.json is missing' {
    $fixture.hasDbSnapshot = $false
    try {
        Assert-Rejected { & (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher } 'database check snapshot is missing'
    } finally { $fixture.hasDbSnapshot = $true }
}
Write-Output "RL2120 runner: $script:passed passed, 0 failed, 0 skipped (bundled JSON, launcher and HTTPS STUB)."
