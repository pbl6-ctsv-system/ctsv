#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('Export', 'Check', 'Apply')][string]$Action = 'Check',
    [PSCredential]$SpecialistCredential,
    [ValidateNotNullOrEmpty()][string]$SourceCsvDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Read-DrlVerifiedBytes([string]$Path, [string]$Digest, [string]$Format) {
    $bytes = [IO.File]::ReadAllBytes($Path)
    $stream = [IO.MemoryStream]::new($bytes, $false)
    try { $hash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
    finally { $stream.Dispose() }
    if ($hash -ne $Digest) { throw "RL2120 $Format SHA-256 mismatch for $([IO.Path]::GetFileName($Path))." }
    return ,$bytes
}

function ConvertFrom-DrlCsvScore([string]$Score) {
    # The original CSVs use two decimal places. Only a trailing zero may be removed.
    if ($Score -cnotmatch '^([0-9]+\.[0-9])0\z') {
        throw 'RL2120 CSV score cannot be converted exactly to one decimal place.'
    }
    return $Matches[1]
}

function Get-DrlCsvForm([string]$Directory) {
    if (-not (Test-Path -LiteralPath $Directory -PathType Container)) { throw 'RL2120 CSV source directory not found.' }
    $Directory = (Resolve-Path -LiteralPath $Directory).ProviderPath
    # Pin all four original exports before decoding any CSV.
    $digests = @{
        RLBieuMau = '35d082ab4e3d85e7d37748c386cd4d1a4439bc1df7902e7b3dbe230d8440cafe'
        RLNhomTieuChi = '702201274a396a4803c1c49b492b3003c4627db7c2309f4e7a39a19ec90ae892'
        RLBieuMauCT = '99b2172c7270adcdfb855bc8a9b5cd4632e68b7f0b58dd3d7bf4bf2b08510386'
        RLXepLoai = '716ef0903a6e4fc07e221c8fdb829428046ec0252a44e55e9be11d703b9d5db1'
    }
    $data = @{}
    foreach ($name in $digests.Keys) {
        $data[$name] = Read-DrlVerifiedBytes (Join-Path $Directory "$name.csv") $digests[$name] 'CSV'
    }
    foreach ($name in $digests.Keys) {
        $csv = [Text.Encoding]::UTF8.GetString($data[$name]).TrimStart([char]0xFEFF)
        $data[$name] = @($csv | ConvertFrom-Csv)
    }

    $form = $data.RLBieuMau[0]
    $codeById = @{}
    foreach ($row in $data.RLBieuMauCT) { $codeById[$row.ID] = $row.MaNoiDung }
    $groups = foreach ($group in $data.RLNhomTieuChi) {
        $criteria = foreach ($row in $data.RLBieuMauCT) {
            if ($row.NhomTieuChiID -ne $group.ID) { continue }
            [ordered]@{
                criterionCode = $row.MaNoiDung
                kind = if ($row.LoaiDong -eq '0') { 'SCORING' } else { 'GUIDANCE' }
                displayOrder = [long]$row.ThuTu
                content = $row.NoiDung
                outlineLabel = if ($row.MucLuc) { $row.MucLuc }
                maxScore = if ($row.DiemToiDa) { ConvertFrom-DrlCsvScore $row.DiemToiDa }
                parentCriterionCode = if ($row.TieuChiChaID) { $codeById[$row.TieuChiChaID] }
            }
        }
        [ordered]@{
            displayOrder = [long]$group.ThuTu
            name = $group.TenNhom
            maxScore = ConvertFrom-DrlCsvScore $group.DiemToiDa
            criteria = @($criteria)
        }
    }
    $ratings = foreach ($rating in $data.RLXepLoai) {
        [ordered]@{
            minScore = ConvertFrom-DrlCsvScore $rating.DiemToiThieu
            label = $rating.TenXepLoai
        }
    }
    return [ordered]@{
        formCode = $form.MaBieuMau
        title = $form.TenBieuMau
        maxScore = ConvertFrom-DrlCsvScore $form.DiemToiDa
        generalInstructions = $form.HuongDanChung
        groups = @($groups)
        ratingThresholds = @($ratings)
    }
}

function Assert-DrlFormFields($Actual, $Expected, [string[]]$Names) {
    foreach ($name in $Names) {
        if (-not $Actual.Contains($name) -or -not [object]::Equals($Actual[$name], $Expected.$name)) {
            throw "RL2120 v1 mismatch at $name."
        }
    }
}

function Assert-DrlFormId($Id) {
    if ($Id -isnot [string] -or $Id -cnotmatch '^[1-9][0-9]{0,18}\z' -or
        -not [long]::TryParse($Id, [ref]([long]0))) {
        throw 'Invalid RL2120 resource ID.'
    }
}

function Assert-DrlFormVersion($Version) {
    Assert-DrlFormId $Version.formVersionId
    Assert-DrlFormFields $Version @{ formCode = 'RL2120'; formVersion = [long]1; baseFormVersionId = $null } @(
        'formCode', 'formVersion', 'baseFormVersionId')
}

function Assert-DrlReferenceForm($Actual, $Expected, [string]$Id) {
    Assert-DrlFormVersion $Actual
    if ($Actual.formVersionId -cne $Id -or $Actual.groups.Count -ne $Expected.groups.Count -or
        $Actual.ratingThresholds.Count -ne $Expected.ratingThresholds.Count) {
        throw 'RL2120 v1 mismatch in detail ID, groups or thresholds.'
    }
    Assert-DrlFormFields $Actual $Expected @('title', 'generalInstructions', 'maxScore')
    for ($i = 0; $i -lt $Expected.ratingThresholds.Count; $i++) {
        Assert-DrlFormFields $Actual.ratingThresholds[$i] $Expected.ratingThresholds[$i] @('minScore', 'label')
    }
    $groupIds = @{}
    $criterionIds = @{}
    for ($i = 0; $i -lt $Expected.groups.Count; $i++) {
        $group = $Actual.groups[$i]
        $sourceGroup = $Expected.groups[$i]
        Assert-DrlFormId $group.groupId
        if ($groupIds.Contains($group.groupId) -or $group.criteria.Count -ne $sourceGroup.criteria.Count) {
            throw 'RL2120 v1 mismatch in group ID or criterion count.'
        }
        $groupIds[$group.groupId] = $true
        Assert-DrlFormFields $group $sourceGroup @('displayOrder', 'name', 'maxScore')
        $byId = @{}
        foreach ($row in $group.criteria) {
            Assert-DrlFormId $row.criterionId
            if ($criterionIds.Contains($row.criterionId)) { throw 'RL2120 v1 mismatch in criterion IDs.' }
            $criterionIds[$row.criterionId] = $true
            $byId[$row.criterionId] = $row.criterionCode
        }
        for ($j = 0; $j -lt $sourceGroup.criteria.Count; $j++) {
            $row = $group.criteria[$j]
            $sourceRow = $sourceGroup.criteria[$j]
            Assert-DrlFormFields $row $sourceRow @('criterionCode', 'kind', 'displayOrder', 'content', 'outlineLabel', 'maxScore')
            $parentCode = if ($null -ne $row.parentCriterionId) {
                Assert-DrlFormId $row.parentCriterionId
                if (-not $byId.Contains($row.parentCriterionId)) { throw 'RL2120 v1 mismatch in parent group.' }
                $byId[$row.parentCriterionId]
            }
            if (-not $row.Contains('parentCriterionId') -or -not [object]::Equals($parentCode, $sourceRow.parentCriterionCode)) {
                throw 'RL2120 v1 mismatch in parent link.'
            }
        }
    }
}

function Find-DrlReferenceVersion($Token) {
    # Versions are sorted newest first. A page of size one locates v1 without walking all versions.
    $query = "${formPath}?formCode=RL2120&page="
    $page = Get-DrlResponse (Invoke-DrlRequest "${query}0&size=1" $Token) 'RL2120 lookup'
    $total = $page.page.totalElements
    if ($total -isnot [long] -or $total -lt 0 -or $page.page.totalPages -ne $total -or
        $page.page.number -ne 0 -or $page.page.size -ne 1 -or $page.items.Count -ne [Math]::Min(1L, $total)) {
        throw 'Invalid RL2120 lookup page.'
    }
    if ($total -eq 0) { return }
    if ($total -gt 1) {
        $page = Get-DrlResponse (Invoke-DrlRequest "$query$($total - 1)&size=1" $Token) 'RL2120 oldest version'
        if ($page.page.totalElements -ne $total -or $page.page.number -ne ($total - 1) -or $page.items.Count -ne 1) {
            throw 'RL2120 versions changed during lookup. Run Check again.'
        }
    }
    Assert-DrlFormVersion $page.items[0]
    return $page.items[0].formVersionId
}

function Invoke-DrlReferenceSeed($Token, $Form, [switch]$Apply) {
    $id = Find-DrlReferenceVersion $Token
    $outcome = 'REUSED'
    if (-not $id) {
        if (-not $Apply) { return 'RL2120 v1 MISSING' }
        # One immutable seed command per actor. An explicit rerun reuses this UUID and payload.
        $result = Invoke-DrlRequest $formPath $Token $Form '45f2b796-a4d3-442e-99b8-5b81bc72e4f8'
        if ($null -eq $result -or $result.Status -ne 201 -or -not $result.Body) {
            $status = if ($result) { "HTTP $($result.Status), $(Get-DrlErrorCode $result.Body)" } else { 'unknown outcome' }
            throw "RL2120 POST failed ($status). Run Check before retrying."
        }
        Assert-DrlFormVersion $result.Body
        $id = $result.Body.formVersionId
        if ($result.Replayed -cnotin @('true', 'false')) { throw 'Invalid RL2120 replay status. Run Check.' }
        if ($result.Replayed -ceq 'false') { $outcome = 'CREATED' }
    }
    $detail = Get-DrlResponse (Invoke-DrlRequest "$formPath/$id" $Token) 'RL2120 detail'
    Assert-DrlReferenceForm $detail $Form $id
    return "RL2120 v1 $outcome formVersionId=$id"
}

$template = Join-Path $PSScriptRoot 'templates/RL2120-v1.json'
$bytes = Read-DrlVerifiedBytes $template '4dd15d2f0e38bf93baabe99509f49242427cba50855ff3a4958f563a0c9d6434' 'JSON'
# Preserve object property order even on PowerShell 7.0–7.2.
$reference = [Text.Encoding]::UTF8.GetString($bytes) | ConvertFrom-Json
if ($PSBoundParameters.ContainsKey('SourceCsvDirectory')) {
    $fromCsv = Get-DrlCsvForm $SourceCsvDirectory
    if ((ConvertTo-Json $fromCsv -Depth 8 -Compress) -cne (ConvertTo-Json $reference -Depth 8 -Compress)) {
        throw 'RL2120 CSV content differs from the bundled template.'
    }
}
if ($Action -eq 'Export') {
    # A redirected pwsh process can inherit an OEM code page on Windows.
    ConvertTo-Json -InputObject $reference -Depth 8 -Compress -EscapeHandling EscapeNonAscii
    return
}
if (-not $SpecialistCredential -or $SpecialistCredential.UserName -cnotmatch '^[0-9]{1,20}\z') {
    throw 'Check and Apply require -SpecialistCredential for an approved DEV staff login.'
}

$applyForm = $Action -eq 'Apply'
. (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
$formPath = '/api/ctsv/drl/quan-ly/bieu-mau'
$session = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
$token = $null
try {
    $token = Open-DrlSession $SpecialistCredential $session
    $bootstrap = Get-DrlBootstrap $token
    if ($bootstrap.identity.staffId -cnotmatch '^[1-9][0-9]*\z' -or
        'drl.round.manage' -cnotin $bootstrap.managementPermissions['DRL']) {
        throw 'The DEV specialist needs drl.round.manage on cv_ctsv/DRL.'
    }
    Invoke-DrlReferenceSeed $token $reference -Apply:$applyForm
} finally {
    if ($token) {
        $null = Invoke-DrlRequest "$authPath/dang-xuat" -Session $session -Logout
        $token.Dispose()
    }
}
