#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('Check','Prepare','Smoke')][string]$Action = 'Check',
    [switch]$Resume,
    [string[]]$ClassRoundId = @('190','127')
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($Resume -and $Action -ne 'Smoke') { throw 'Resume chỉ dùng với Smoke.' }
if (@($ClassRoundId | Where-Object { $_ -notmatch '^[1-9][0-9]*$' }).Count) { throw 'ClassRoundId không hợp lệ.' }

$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$devHome = Get-DevHome $root
$config = Read-DevConfig $devHome
if ($config.Root -cne $root) { throw 'Sai checkout DEV.' }
& (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
if ($LASTEXITCODE -ne 0) { throw 'Launcher preflight thất bại.' }
$origin = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
$backend = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
$ledgerPath = Join-Path $devHome 'drl-m2-acceptance.dpapi.json'
$manifestPath = Join-Path $devHome 'drl-m2-verify-manifest.json'
$markerPath = Join-Path $devHome 'drl-signing-smoke-state.json'
$out = Join-Path $root 'target/drl-112-dev-real'
New-Item -ItemType Directory -Force -Path $out | Out-Null
if (!(Test-Path -LiteralPath $ledgerPath) -or !(Test-Path -LiteralPath $manifestPath)) { throw 'Thiếu ledger hoặc manifest M2 đã xác minh.' }
$ledger = Get-Content -Raw -LiteralPath $ledgerPath | ConvertFrom-Json -AsHashtable
$manifest = Get-Content -Raw -LiteralPath $manifestPath | ConvertFrom-Json -AsHashtable
if ($ledger.root -cne $root -or $manifest.root -cne $root) { throw 'Ledger không thuộc checkout hiện tại.' }
$wanted = @($ClassRoundId | Sort-Object -Unique)
$known = @($ledger['classes'] | ForEach-Object { [string]$_['classRoundId'] })
if (@($wanted | Where-Object { $_ -notin $known }).Count) { throw 'ClassRoundId không thuộc fixture M2 đã xác minh.' }

function Invoke-DrlSigningHttp($Who,[string]$Path,[string]$Method='GET',$Body=$null,[string]$Key='', [string]$Tag='') {
    $headers = @{ Origin = $origin; Accept = 'application/json' }
    if ($Method -ne 'GET') { $headers['X-CSRF-Protection'] = '1' }
    if ($Key) { $headers['Idempotency-Key'] = $Key }
    if ($Tag) { $headers['If-Match'] = $Tag }
    $p = @{ Uri = "$backend$Path"; Method = $Method; WebSession = $Who.session; Headers = $headers
        TimeoutSec = 180; MaximumRedirection = 0; SkipHttpErrorCheck = $true; NoProxy = $true }
    if ($Who.token) { $p.Authentication = 'Bearer'; $p.Token = $Who.token }
    if ($null -ne $Body) { $p.ContentType = 'application/json'; $p.Body = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $Body -Compress)) }
    try { $r = Invoke-WebRequest @p } catch { throw 'HTTP không xác định. Đọc GET và marker trước khi tiếp tục.' }
    $value = $null
    if ($r.Content) { try { $value = ConvertFrom-Json $(if ($r.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($r.Content) } else { $r.Content }) -AsHashtable } catch { $value = $null } }
    return @{ Status = [int]$r.StatusCode; Body = $value; ETag = [string]($r.Headers['ETag'] | Select-Object -First 1); Replayed = [string]($r.Headers['Idempotency-Replayed'] | Select-Object -First 1) }
}

function Open-DrlSigningSession([string]$Username,[string]$Password) {
    $who = @{ session = [Microsoft.PowerShell.Commands.WebRequestSession]::new(); token = $null; username = $Username }
    $r = Invoke-DrlSigningHttp $who '/api/xac-thuc/dang-nhap' 'POST' @{ username = $Username; password = $Password }
    if ($r.Status -notin @(200,201) -or !$r.Body.accessToken) { throw 'Đăng nhập thất bại cho actor trong manifest.' }
    $who.token = ConvertTo-SecureString $r.Body.accessToken -AsPlainText -Force
    return $who
}

$bootstrap = Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-v120-bootstrap.dpapi.json') | ConvertFrom-Json -AsHashtable
$generation = & sqlcmd.exe -S "tcp:127.0.0.1,$(Get-Dev2022Port)" -d ctsv_dev -E -C -b -W -h -1 -Q 'SET NOCOUNT ON; SELECT CONVERT(varchar(36),database_guid) FROM sys.database_recovery_status WHERE database_id=DB_ID()'
if ($LASTEXITCODE -ne 0 -or !$generation -or $bootstrap.root -cne $root -or
    $generation.Trim() -ne $ledger.databaseGuid -or $generation.Trim() -ne $bootstrap.databaseGuid -or
    $generation.Trim() -ne $manifest.databaseGuid -or $manifest.roundId -ne $ledger.roundId) { throw 'Sai thế hệ dữ liệu DEV.' }
$sessions = @{}
function Get-DrlSigner([string]$key) {
    if ($sessions.ContainsKey($key)) { return $sessions[$key] }
    $rows = @($manifest.personas | Where-Object { $_['key'] -ceq $key })
    if ($rows.Count -ne 1) { throw 'Không xác định duy nhất người ký.' }
    $row = $rows[0]
    $tab = if ($key -match '^leader') { 'student' } else { 'staff' }
    $lookup = $tab + ':' + $row.profileId
    $rec = $bootstrap.accounts[$lookup] ?? $ledger.accounts[$lookup]
    if (!$rec -or $rec.username -cne $row.username -or !$rec.accountId) { throw 'Sai liên kết tài khoản thử.' }
    $who = Open-DrlSigningSession $rec.username (Open-DevSecret $rec.passwordProtected)
    $self = Invoke-DrlSigningHttp $who '/api/xac-thuc/toi'
    $access = Invoke-DrlSigningHttp $who '/api/ctsv/nen-tang/toi/quyen-han'
    if ($self.Status -ne 200 -or $self.Body.accountId -ne $rec.accountId -or $access.Status -ne 200 -or
        $access.Body.identity[$tab+'Id'] -ne $row.profileId) { throw 'Danh tính phiên không khớp dữ liệu thử.' }
    $who.userId = $access.Body.identity.userId
    $who.accountId = $rec.accountId
    $sessions[$key] = $who
    return $who
}

function Confirm-DrlEmail($admin,$who) {
    $path = "/api/ctsv/nen-tang/quan-tri/phan-quyen/nguoi-dung/$($who.userId)"
    $current = Invoke-DrlSigningHttp $admin $path
    if ($current.Status -ne 200 -or !$current.Body.active -or $current.Body.accountIds -notcontains $who.accountId -or
        $current.Body.userId -ne $who.userId -or !$current.ETag) { throw "Không xác minh được hồ sơ ký, HTTP $($current.Status)." }
    if ($current.Body['email']) { return }
    if ($Action -eq 'Prepare') {
        $address = 'drl112-' + [guid]::NewGuid().ToString('N') + '@example.test'
        $patch = Invoke-DrlSigningHttp $admin $path PATCH @{email=$address;reason='DRL-112 kiểm ký STUB trên hai lớp DEV, bổ sung email thử còn thiếu'} '' $current.ETag
        $read = Invoke-DrlSigningHttp $admin $path
        if ($patch.Status -notin 200,204 -or $read.Status -ne 200 -or $read.Body.email -cne $address) {
            throw "Cập nhật email chưa xác minh được, HTTP $($patch.Status)."
        }
    }
    return 1
}

function Get-DrlPdfSha($Who,[string]$FileId,[int]$Expected=200) {
    if ($FileId -notmatch '^[1-9][0-9]*$') { throw 'fileId không hợp lệ.' }
    $r = Invoke-WebRequest -Uri "$backend/api/ctsv/tep/$FileId/noi-dung" -WebSession $Who.session -Headers @{Origin=$origin;Accept='application/pdf, application/problem+json'} -Authentication Bearer -Token $Who.token -TimeoutSec 90 -MaximumRedirection 0 -SkipHttpErrorCheck -NoProxy
    if ($r.StatusCode -ne $Expected) { throw "PDF trả HTTP $($r.StatusCode), cần $Expected." }
    if ($Expected -eq 200) {
        if ($r.Content -isnot [byte[]] -or [Text.Encoding]::ASCII.GetString($r.Content,0,5) -cne '%PDF-') { throw 'Thiếu PDF.' }
        return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($r.Content)).ToLowerInvariant()
    }
}

$classes = @($manifest.classes | Where-Object { $_.classRoundId -in $wanted })
if ($classes.Count -ne $wanted.Count) { throw 'Thiếu dữ liệu lớp.' }
$keys = foreach ($class in $classes) {
    $class.facultyKey = if ($class.classRoundId -eq $ledger.classes[0].classRoundId) { $manifest.regularFacultyKey } else { $manifest.facultyKey }
    $class.leaderKey
    $class.advisorKey
    $class.facultyKey
}
if ($Action -in 'Prepare','Check') {
    $admin = Open-DrlSigningSession $config.Accounts.admin.Username (Open-DevSecret $config.Accounts.admin.Password)
    $missing = 0
    foreach ($key in ($keys | Sort-Object -Unique)) {
        $missing += [int](Confirm-DrlEmail $admin (Get-DrlSigner $key))
    }
    Write-Output "Signers=$($sessions.Count) missingBefore=$missing action=$Action"
}

if ($Action -ne 'Smoke') {
    $checked = 0
    foreach ($classId in $wanted) {
        $leader = Get-DrlSigner ($classes | Where-Object classRoundId -eq $classId).leaderKey
        $dossier = Invoke-DrlSigningHttp $leader "/api/ctsv/drl/lop/lop-dot/$classId/ho-so"
        if ($dossier.Status -ne 200 -or !$dossier.Body.documents) { throw "Không đọc được hồ sơ lớp $classId." }
        foreach ($doc in @($dossier.Body.documents)) {
            $view = Invoke-DrlSigningHttp $leader "/api/ctsv/drl/van-ban/$($doc.documentId)"
            if ($view.Status -ne 200 -or !$view.Body.signingSlots) { throw "SigningDocument lỗi cho tài liệu lớp $classId." }
            $checked++
        }
    }
    if (!$checked -or $checked -ne 2 * $wanted.Count) { throw 'Thiếu văn bản.' }
    $safe = [ordered]@{ action = 'Check'; database = 'DEV2022/ctsv_dev'; classes = $wanted; documentsChecked = $checked; capturedAt = [DateTime]::UtcNow.ToString('o') }
    $safe | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $out 'check.json') -Encoding utf8
    Write-Output "DRL-112 signing preflight PASS: $checked documents, $($wanted.Count) classes."
    exit 0
}


function Read-DrlDocument($who, $id) {
    $doc = Invoke-DrlSigningHttp $who "/api/ctsv/drl/van-ban/$id"
    if ($doc.Status -ne 200 -or $doc.Body.provider -cne 'STUB' -or $doc.Body.documentId -ne $id -or
        $doc.ETag -cnotmatch '^"[0-9a-f]{64}"$') { throw "Văn bản hoặc provider không hợp lệ, HTTP $($doc.Status)." }
    return $doc
}

function Test-DrlCurrentPdf($who, $doc) {
    if ((Get-DrlPdfSha $who $doc.Body.file.fileId) -cne $doc.Body.file.sha256) { throw 'PDF sai SHA-256.' }
}

function Save-DrlMarker {
    $state | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $markerPath -Encoding utf8
}

function Invoke-DrlSlot($who,$id,$role) {
    $before = Read-DrlDocument $who $id
    $slots = @($before.Body.signingSlots | Where-Object signerRole -eq $role)
    if ($slots.Count -ne 1) { throw "Không có đúng một vị trí $role." }
    $slot = $slots[0]
    $path = "/api/ctsv/drl/van-ban/$id/vi-tri/$($slot.slotId)/ky"
    $entry = $state.commands[$path]
    if (!$entry) {
        if ($slot.state -ne 'PREPARED' -or $slot.allowedActions -notcontains 'sign') { throw "Chưa được ký $role." }
        Test-DrlCurrentPdf $who $before
        $entry = @{key=[guid]::NewGuid().ToString(); tag=$before.ETag; file=$before.Body.file.fileId; sha=$before.Body.file.sha256}
        $state.commands[$path] = $entry
        Save-DrlMarker
        $first = Invoke-DrlSigningHttp $who $path POST @{} $entry.key $entry.tag
        if ($first.Status -ne 200 -or $first.Body.state -cne 'SIGNED' -or $first.Replayed -cne 'false') {
            throw "Ký $role HTTP $($first.Status) $($first.Body['errorCode']). Kiểm tra trước khi tiếp tục."
        }
        $entry.attempt = $first.Body.attemptId
        Save-DrlMarker
    } elseif ($slot.state -ne 'SIGNED') {
        throw 'Lượt trước chưa xác nhận SIGNED. Đối chiếu DB trước khi gửi lại.'
    }
    $after = Read-DrlDocument $who $id
    $signed = $after.Body.signingSlots | Where-Object slotId -eq $slot.slotId
    if ($signed.state -ne 'SIGNED' -or !$signed.signedAt -or !$signed.signedBy -or $signed.allowedActions -contains 'sign' -or
        $entry.tag -ceq $after.ETag -or $after.Body.file.fileId -eq $entry.file -or $after.Body.file.sha256 -cne $entry.sha) {
        throw "Sai trạng thái hoặc chuỗi tệp STUB sau ký $role."
    }
    Test-DrlCurrentPdf $who $after
    Get-DrlPdfSha $who $entry.file 404
    $again = Invoke-DrlSigningHttp $who $path POST @{} $entry.key $entry.tag
    if ($again.Status -ne 200 -or $again.Replayed -cne 'true' -or $again.Body.state -cne 'SIGNED' -or
        $again.Body.documentId -ne $id -or $again.Body.slotId -ne $slot.slotId -or
        !$again.Body.attemptId -or ($entry['attempt'] -and $entry.attempt -ne $again.Body.attemptId)) { throw "Replay sai, HTTP $($again.Status)." }
    $changed = Invoke-DrlSigningHttp $who $path POST @{} $entry.key $after.ETag
    $stale = Invoke-DrlSigningHttp $who $path POST @{} ([guid]::NewGuid().ToString()) $entry.tag
    if ($changed.Status -ne 409 -or $changed.Body.errorCode -ne 'IDEMPOTENCY_KEY_REUSED' -or
        $stale.Status -ne 412 -or $stale.Body.errorCode -ne 'ETAG_MISMATCH') {
        throw "Sai kiểm tra thẻ, HTTP $($changed.Status)/$($stale.Status)."
    }
    Write-Host "PASS $role $($after.Body.documentType) replay=200 changed=409 stale=412 previousPDF=404"
    return $again.Body.attemptId
}

if (Test-Path -LiteralPath $markerPath) {
    if (!$Resume) { throw 'Đã có marker. Đọc GET rồi dùng -Resume để đối chiếu.' }
    $state = Get-Content -Raw -LiteralPath $markerPath | ConvertFrom-Json -AsHashtable
    if ($state.root -cne $root -or $state.databaseGuid -ne $generation.Trim() -or $state.roundId -ne $manifest.roundId) {
        throw 'Marker khác thế hệ dữ liệu.'
    }
} else {
    $state = @{root=$root;databaseGuid=$generation.Trim();roundId=$manifest.roundId;commands=@{}}
}
$attempts = [Collections.Generic.List[string]]::new()
foreach ($class in $classes) {
    $leader = Get-DrlSigner $class.leaderKey
    $advisor = Get-DrlSigner $class.advisorKey
    $faculty = Get-DrlSigner $class.facultyKey
    $dossier = Invoke-DrlSigningHttp $leader "/api/ctsv/drl/lop/lop-dot/$($class.classRoundId)/ho-so"
    if ($dossier.Status -ne 200 -or $dossier.Body.documents.Count -ne 2) { throw 'Thiếu hồ sơ.' }
    $docs = @($dossier.Body.documents | ForEach-Object { Read-DrlDocument $leader $_.documentId })
    $summary = @($docs | Where-Object { $_.Body.documentType -eq 'BANG_TONG_HOP' })
    if ($summary.Count -ne 1) { throw 'Thiếu bảng tổng hợp.' }
    $id = $summary[0].Body.documentId
    foreach ($other in $classes) {
        if ($other.classRoundId -eq $class.classRoundId) { continue }
        $outside = Get-DrlSigner $other.leaderKey
        if ((Invoke-DrlSigningHttp $outside "/api/ctsv/drl/van-ban/$id").Status -ne 404) {
            throw 'Lớp trưởng khác lớp đọc được văn bản.'
        }
        Get-DrlPdfSha $outside $summary[0].Body.file.fileId 404
        Write-Host 'PASS cross-class document=404 PDF=404'
    }
    $dual = $advisor.userId -eq $faculty.userId
    if (@($docs.Body.signingSlots | Where-Object { $_.signerRole -ne 'khoa' -and $_.state -ne 'SIGNED' }).Count) {
        if ($dual) {
            $early = Read-DrlDocument $faculty $id
            if (($early.Body.signingSlots | Where-Object signerRole -eq 'khoa').allowedActions -contains 'sign') { throw 'Khoa được ký sớm.' }
        } else {
            if ((Invoke-DrlSigningHttp $faculty "/api/ctsv/drl/van-ban/$id").Status -ne 404) { throw 'Khoa đọc được trước bàn giao.' }
            Get-DrlPdfSha $faculty $summary[0].Body.file.fileId 404
        }
        Write-Host "PASS pre-handover dual=$dual"
    }
    $roles = if ($dual) { 'gvcn','lop_truong' } else { 'lop_truong','gvcn' }
    foreach ($role in $roles) {
        $actor = if ($role -eq 'gvcn') { $advisor } else { $leader }
        foreach ($doc in $docs) {
            $attempts.Add((Invoke-DrlSlot $actor $doc.Body.documentId $role))
        }
    }
    foreach ($doc in $docs) { Test-DrlCurrentPdf $faculty (Read-DrlDocument $faculty $doc.Body.documentId) }
    $attempts.Add((Invoke-DrlSlot $faculty $id 'khoa'))
    $final = Invoke-DrlSigningHttp $leader "/api/ctsv/drl/lop/lop-dot/$($class.classRoundId)/ho-so"
    if ($final.Status -ne 200 -or $final.Body.documents.Count -ne 2) { throw 'Không đọc lại được hồ sơ.' }
    foreach ($doc in $final.Body.documents) {
        $current = Read-DrlDocument $leader $doc.documentId
        if ($current.Body.file.fileId -ne $doc.file.fileId -or @($doc.signingSlots | Where-Object state -ne SIGNED).Count) {
            throw 'Hồ sơ và GET văn bản không đồng nhất.'
        }
    }
}
if ($attempts.Count -eq 0 -or @($attempts | Sort-Object -Unique).Count -ne 5 * $classes.Count) { throw 'Thiếu lượt ký.' }
@{database='DEV2022/ctsv_dev';provider='STUB';classes=$classes.Count;actors=$sessions.Count;verified=$attempts.Count;utc=[datetime]::UtcNow.ToString('o')} |
    ConvertTo-Json | Set-Content -LiteralPath (Join-Path $out 'smoke.json') -Encoding utf8
Write-Host "DRL-112 HTTP STUB PASS $($attempts.Count) signatures, $($sessions.Count) actors."
