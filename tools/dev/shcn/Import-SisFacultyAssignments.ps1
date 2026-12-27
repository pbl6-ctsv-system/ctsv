#requires -Version 7.0
[CmdletBinding()]
param(
 [ValidateSet('plan','apply')][string]$Action='plan',
 [ValidatePattern('^[0-9]{4}-[0-9]{4}$')][string]$SchoolYear='2026-2027',
 [ValidatePattern('^[0-9]{4}$')][string]$Semester='2610',
 [switch]$SubmitCompleteFaculties,
 [switch]$ReplaceManualCnttWithSourceDraft
)
# v1.0.0. Owner 24/12/2026: inherit existing SIS GVCN relations, never invent a teacher.
# SQL is SELECT-only. All SHCN writes use the existing head-scoped native workflow APIs.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/SisAssignments.Plan.ps1"
$taskPackage='ctsv.shcn.sis-faculty-assignments'
$taskVersion='1.0.0'
$taskOut=Join-Path $shcnRoot ('target/shcn-sis-faculty-assignments-'+$SchoolYear+'-'+$Semester)
if($ReplaceManualCnttWithSourceDraft){
 if($SchoolYear -cne '2026-2027' -or $Semester -cne '2610'){throw 'The owner-approved CNTT replacement applies only to 2026-2027 / 2610'}
 $taskOut=Join-Path $shcnRoot ('target/shcn-sis-cntt-replacement-'+$SchoolYear+'-'+$Semester)
}
$taskStateDir=Join-Path $shcnHome 'shcn-sis-faculty-assignments-v1'
$taskStateFile=Join-Path $taskStateDir ($SchoolYear+'-'+$Semester+'.json')
$taskState=$null
$taskBase='/api/shcn/khoa'
$taskEpoch='8d562d07-9e01-433e-819c-f811e843857b'
$taskStartYear=[int]$SchoolYear.Substring(0,4)
$taskMaxPeriod=[long]$taskStartYear*10000+[int]$Semester
$taskMutex=[Threading.Mutex]::new($false,'Local\CTSV-shcn-sis-faculty-'+$SchoolYear+'-'+$Semester)
$taskLocked=$false

function Save-ImportState {
 [void][IO.Directory]::CreateDirectory($taskStateDir)
 $temporary=Join-Path $taskStateDir ('pending-'+[guid]::NewGuid().ToString('N')+'.json')
 $allowed=[IO.Path]::GetFullPath($taskStateDir)+[IO.Path]::DirectorySeparatorChar
 foreach($path in @($temporary,$taskStateFile)){
  if(-not [IO.Path]::GetFullPath($path).StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase)){throw 'State path escaped owned DEV directory'}
 }
 [IO.File]::WriteAllText($temporary,($script:taskState|ConvertTo-Json -Depth 20),[Text.UTF8Encoding]::new($false))
 [IO.File]::Move($temporary,$taskStateFile,$true)
}
function Read-ImportInputs {
 $semesters=@(Read-ShcnRows 'SELECT id,ma,nam_hoc_nguon FROM dbo.hoc_ky WHERE he_thong_nguon_id=@p0 AND ma=@p1 AND dang_hien_dien_nguon=1' @($shcnSourceId,$Semester))
 if($semesters.Count -ne 1 -or $semesters[0].nam_hoc_nguon -cne $SchoolYear){throw 'One matching current semester/school-year source record is required'}
 $classes=@(Read-ShcnRows @'
SELECT l.id class_id,l.ma class_code,l.ten class_name,d.ma faculty_code,d.ten faculty_name,
 CASE WHEN l.ma IS NOT NULL AND DATALENGTH(l.ma)>0 AND DATALENGTH(l.ma)<=64 AND l.ma=TRIM(l.ma)
  AND CONVERT(nvarchar(128),CONVERT(varchar(32),l.ma)) COLLATE Latin1_General_100_BIN2=l.ma COLLATE Latin1_General_100_BIN2
  AND (SELECT COUNT_BIG(*) FROM dbo.lop_sinh_hoat x WHERE x.he_thong_nguon_id=l.he_thong_nguon_id AND x.dang_hien_dien_nguon=1 AND x.ma=l.ma)=1 THEN 1 ELSE 0 END selectable
FROM dbo.lop_sinh_hoat l JOIN dbo.don_vi d ON d.id=l.khoa_quan_ly_id AND d.he_thong_nguon_id=l.he_thong_nguon_id
WHERE l.he_thong_nguon_id=@p0 AND l.dang_hien_dien_nguon=1 AND d.dang_hien_dien_nguon=1 AND TRIM(d.ma_bo_phan_nguon)=N'199'
ORDER BY d.ma,l.ma,l.id
'@ @($shcnSourceId))
 if($classes.Count -eq 0){throw 'No active source faculty classes; refusing an empty import'}
 $history=@(Read-ShcnRows @'
SELECT l.id class_id,p.id local_assignment_id,p.ma_dinh_danh_ben_ngoai source_assignment_id,
 h.ma semester_code,h.nam_hoc_nguon source_year,
 CONVERT(bigint,TRY_CONVERT(int,LEFT(h.nam_hoc_nguon,4)))*10000+TRY_CONVERT(int,h.ma) period_rank,
 p.can_bo_chu_nhiem_id gvcn_id,c.ma_cb teacher_code,c.ho_ten teacher_name,
 CASE WHEN c.id IS NOT NULL AND c.dang_hien_dien_nguon=1 AND c.don_vi_nguon_id=l.khoa_quan_ly_id
  AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'
  AND c.ma_cb IS NOT NULL AND DATALENGTH(c.ma_cb)>0 AND DATALENGTH(c.ma_cb)<=64
  AND CONVERT(nvarchar(128),CONVERT(varchar(32),c.ma_cb)) COLLATE Latin1_General_100_BIN2=c.ma_cb COLLATE Latin1_General_100_BIN2
  AND (SELECT COUNT_BIG(*) FROM dbo.can_bo x WHERE x.he_thong_nguon_id=c.he_thong_nguon_id AND x.ma_cb=c.ma_cb)=1 THEN 1 ELSE 0 END eligible
FROM dbo.phan_cong_co_van_lop p
JOIN dbo.lop_sinh_hoat l ON l.id=p.lop_id AND l.he_thong_nguon_id=p.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
JOIN dbo.hoc_ky h ON h.id=p.hoc_ky_id AND h.he_thong_nguon_id=p.he_thong_nguon_id AND h.dang_hien_dien_nguon=1
LEFT JOIN dbo.can_bo c ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=p.he_thong_nguon_id
WHERE p.he_thong_nguon_id=@p0 AND p.dang_hien_dien_nguon=1
 AND h.nam_hoc_nguon LIKE N'[12][0-9][0-9][0-9]-[12][0-9][0-9][0-9]' AND h.ma LIKE N'[0-9][0-9][0-9][0-9]'
 AND CONVERT(bigint,TRY_CONVERT(int,LEFT(h.nam_hoc_nguon,4)))*10000+TRY_CONVERT(int,h.ma)<=@p1
ORDER BY l.id,period_rank DESC,p.id
'@ @($shcnSourceId,$taskMaxPeriod))
 $heads=@(Read-ShcnRows @'
SELECT d.ma faculty_code,c.id staff_id,c.ma_cb staff_code,c.ho_ten head_name,c.nguoi_dung_id user_id,
 a.TenDangNhap username,LOWER(CONVERT(varchar(36),a.ID)) account_id
FROM dbo.can_bo c JOIN dbo.don_vi d ON d.id=c.don_vi_nguon_id AND d.he_thong_nguon_id=c.he_thong_nguon_id
LEFT JOIN dbo.nguoi_dung u ON u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
LEFT JOIN dbo.dinh_danh_dang_nhap i ON i.nguoi_dung_id=u.id AND i.ma_nha_cung_cap=@p1 AND i.thoi_diem_xac_minh IS NOT NULL
LEFT JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=i.ma_chu_the_dang_nhap AND a.TenDangNhapChuanHoa=c.ma_cb COLLATE Latin1_General_100_BIN2 AND a.TrangThai=1
WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1 AND d.dang_hien_dien_nguon=1
 AND TRIM(d.ma_bo_phan_nguon)=N'199' AND TRIM(c.ma_chuc_vu_nguon)=N'CV1209'
 AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'
ORDER BY d.ma,c.id
'@ @($shcnSourceId,$shcnBase))
 $raw=[ordered]@{classes=$classes;history=$history;heads=$heads}
 $rawJson=ConvertTo-Json -InputObject $raw -Depth 8 -Compress
 @{classes=$classes;history=$history;heads=$heads;hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($rawJson)))}
}
function Read-YearLists {
 @(Read-ShcnRows 'SELECT id,ma_khoa,nam_hoc,phien_ban,trang_thai,ma_nguoi_lap,ly_do_dieu_chinh FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc=@p0 ORDER BY ma_khoa,id' @($SchoolYear))
}
function Read-OwnedDetail([string]$Id,[string]$Token){
 $response=Invoke-ShcnApi GET ($taskBase+'/phan-cong/'+$Id) $Token
 Assert-ShcnResponse $response @(200) 'Read current assignment detail'
 $response.Body
}
function Test-OwnedRoot($Root,$Entry){
 if($Root.maKhoa -cne $Entry.faculty -or $Root.namHoc -cne $SchoolYear -or $Root.maNguoiLap -ine $Entry.accountId -or $Root.lyDoDieuChinh -cne $Entry.reason){throw 'Assignment ownership differs; preserve it for owner review'}
}
try {
 try{$taskLocked=$taskMutex.WaitOne(0)}catch [Threading.AbandonedMutexException]{$taskLocked=$true}
 if(-not $taskLocked){throw 'Another inheritance import is running for this year/semester'}
 Open-ShcnTarget
 [void][IO.Directory]::CreateDirectory($taskOut)
 $inputs=Read-ImportInputs
 $rows=@(Resolve-SisFacultyAssignments $inputs.classes $inputs.history)
 if($ReplaceManualCnttWithSourceDraft){$rows=@($rows|Where-Object faculty_code -CEQ '102')}
 $existing=@(Read-YearLists)
 $summary=@($rows|Group-Object faculty_code|ForEach-Object {
  $group=$_;$submitted=@($existing|Where-Object {$_.ma_khoa -ceq $group.Name -and $_.trang_thai -ceq 'DA_GUI_CHUYEN_VIEN'})
  $heads=@($inputs.heads|Where-Object {$_.faculty_code -ceq $group.Name})
  $ready=@($group.Group|Where-Object status -CEQ 'READY')
  [pscustomobject][ordered]@{faculty=$group.Name;name=$group.Group[0].faculty_name;classes=$group.Count;ready=$ready.Count;unresolved=$group.Count-$ready.Count;alreadySubmitted=$submitted.Count -gt 0;eligibleHeads=$heads.Count;headAccount=$(if($heads.Count -eq 1){$heads[0].username}else{$null});sourceSemesters=(@($ready|ForEach-Object source_semester|Sort-Object -Unique)-join ',')}
 })
 $rows|Export-Csv -LiteralPath (Join-Path $taskOut 'source-plan.csv') -Encoding utf8BOM
 @($rows|Where-Object {$_.status -cne 'READY' -and ($ReplaceManualCnttWithSourceDraft -or $_.faculty_code -notin @($summary|Where-Object alreadySubmitted|ForEach-Object faculty))})|Export-Csv -LiteralPath (Join-Path $taskOut 'needs-review.csv') -Encoding utf8BOM
 $plan=[ordered]@{package=$taskPackage;version=$taskVersion;schoolYear=$SchoolYear;semester=$Semester;sourceEpoch=$taskEpoch;sourceHash=$inputs.hash;recordedAtUtc=[DateTime]::UtcNow.ToString('o');policy='CURRENT_OR_LATEST_ELIGIBLE_EXISTING_GVCN_ONLY_NO_CVHT_NO_NEW_PERSON';replaceManualCnttWithSourceDraft=[bool]$ReplaceManualCnttWithSourceDraft;faculties=$summary}
 $plan|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $taskOut 'plan.json') -Encoding utf8
 if($Action -eq 'plan'){$summary|Format-Table -AutoSize|Out-String|Write-Output;Write-Output ('Plan only; no business writes. CSV: '+(Join-Path $taskOut 'source-plan.csv'));return}

 if(Test-Path -LiteralPath $taskStateFile){
  $script:taskState=Get-Content -LiteralPath $taskStateFile -Raw|ConvertFrom-Json -AsHashtable
  if($taskState.package -cne $taskPackage -or $taskState.version -cne $taskVersion -or $taskState.root -ine $shcnRoot -or $taskState.sourceEpoch -cne $taskEpoch -or $taskState.schoolYear -cne $SchoolYear -or $taskState.semester -cne $Semester){throw 'Import state belongs to another package/target/source'}
 }else{
  $script:taskState=[ordered]@{package=$taskPackage;version=$taskVersion;root=$shcnRoot;sourceEpoch=$taskEpoch;schoolYear=$SchoolYear;semester=$Semester;faculties=@{}}
 }
 $results=[Collections.Generic.List[object]]::new()
 foreach($faculty in $summary){
  $code=[string]$faculty.faculty
  $currentLists=@(Read-YearLists|Where-Object ma_khoa -CEQ $code)
  if(@($currentLists|Where-Object trang_thai -CEQ 'DA_GUI_CHUYEN_VIEN').Count -and -not $ReplaceManualCnttWithSourceDraft){$results.Add(@{faculty=$code;status='PRESERVED_ALREADY_SUBMITTED';writes=0});continue}
  if($faculty.eligibleHeads -ne 1 -or -not $faculty.headAccount){$results.Add(@{faculty=$code;status='BLOCKED_HEAD_IDENTITY';writes=0});continue}
  if($faculty.ready -eq 0){$results.Add(@{faculty=$code;status='NO_EXISTING_ELIGIBLE_GVCN';writes=0;unresolved=$faculty.unresolved});continue}
  $fresh=Read-ImportInputs
  if($fresh.hash -cne $inputs.hash){throw 'Source changed after planning. Stop and review the new plan before continuing'}
  $head=@($inputs.heads|Where-Object faculty_code -CEQ $code)[0]
  $account=Get-ShcnAccount $head.username
  if($account.account_id -cne $head.account_id -or [long]$account.user_id -ne [long]$head.user_id){throw 'Verified head identity changed'}
  $token=Get-ShcnToken $head.username
  $scope=Invoke-ShcnApi GET ($taskBase+'/pham-vi') $token
  Assert-ShcnResponse $scope @(200) 'Verify current native head scope'
  $allowed=@($scope.Body.khoa|Where-Object {$_.maKhoa -ceq $code -and $_.duocLapNhap -and $_.duocGuiChuyenVien -and $_.coTheChon})
  if($allowed.Count -ne 1){throw "Current head has no write/submit scope for faculty $code"}
  $lines=@(Get-SisAssignmentLines @($rows|Where-Object faculty_code -CEQ $code))
  $wantedHash=Get-SisAssignmentHash $lines
  $drafts=@($currentLists|Where-Object trang_thai -CEQ 'NHAP')
  if(-not $taskState.faculties.Contains($code)){
   if($drafts.Count){$results.Add(@{faculty=$code;status='PRESERVED_EXISTING_OWNER_DRAFT';writes=0});continue}
   $marker=[guid]::NewGuid().ToString()
   $taskState.faculties[$code]=[ordered]@{faculty=$code;accountId=$head.account_id;reason="DEV - kế thừa quan hệ GVCN có sẵn trong SIS theo chấp thuận owner 24/12/2026. Import $taskPackage/$taskVersion; ref $marker";draftId=$null;payloadHash=$wantedHash;lastVersion=$null;step='CREATE_INTENT';writes=0}
   if($ReplaceManualCnttWithSourceDraft){
    $taskState.faculties[$code].reason="DEV - thay phân công CNTT thủ công bằng GVCN từ phan_cong_co_van_lop.can_bo_chu_nhiem_id theo chấp thuận owner 24/12/2026; không sao chép dòng từ danh sách thủ công. Import $taskPackage/$taskVersion; ref $marker"
   }
   Save-ImportState
  }
  $entry=$taskState.faculties[$code]
  if($entry.payloadHash -cne $wantedHash){throw "Planned source content changed for faculty $code; preserve previous import for review"}
  if(-not $entry.draftId){
   $owned=@($drafts|Where-Object {$_.ly_do_dieu_chinh -ceq $entry.reason -and $_.ma_nguoi_lap -ieq $head.account_id})
   if($owned.Count -eq 1){$entry.draftId=[string]$owned[0].id}
   elseif($drafts.Count){throw "An unrelated draft now exists for faculty $code; no overwrite"}
   else{
    try {
     $created=Invoke-ShcnApi POST ($taskBase+'/phan-cong') $token @{maKhoa=$code;namHoc=$SchoolYear;maDanhSachTruoc=$null;lyDoDieuChinh=$entry.reason}
     Assert-ShcnResponse $created @(201) 'Create source-derived faculty draft'
     $entry.draftId=[string]$created.Body.id;$entry.lastVersion=$created.Body.version;$entry.writes++
    }catch{
     $reconciled=@(Read-YearLists|Where-Object {$_.ma_khoa -ceq $code -and $_.trang_thai -ceq 'NHAP' -and $_.ly_do_dieu_chinh -ceq $entry.reason -and $_.ma_nguoi_lap -ieq $head.account_id})
     if($reconciled.Count -ne 1){throw};$entry.draftId=[string]$reconciled[0].id
    }
   }
   $entry.step='CREATED';Save-ImportState
  }
  $detail=Read-OwnedDetail $entry.draftId $token;Test-OwnedRoot $detail $entry
  if($detail.trangThai -cne 'NHAP'){$results.Add(@{faculty=$code;status='PRESERVED_LOCKED_IMPORT';draftId=$entry.draftId;writes=0});continue}
  $actualHash=Get-SisAssignmentHash @($detail.cacPhanCong)
  if($actualHash -cne $wantedHash){
   if($entry.lastVersion -and $detail.version -cne $entry.lastVersion){throw "Draft $($entry.draftId) was changed by another action; preserve it"}
   if($detail.cacPhanCong.Count -gt 0 -and $entry.step -cne 'SAVE_INTENT'){throw 'Existing nonmatching content is not an empty owned import'}
   $entry.lastVersion=$detail.version;$entry.step='SAVE_INTENT';Save-ImportState
   try {
    $saved=Invoke-ShcnApi PUT ($taskBase+'/phan-cong/'+$entry.draftId) $token @{expectedVersion=$detail.version;lyDoDieuChinh=$entry.reason;cacPhanCong=$lines}
    Assert-ShcnResponse $saved @(200) 'Save existing SIS GVCN relations'
    $detail=$saved.Body;$entry.writes++
   }catch{
    $detail=Read-OwnedDetail $entry.draftId $token;Test-OwnedRoot $detail $entry
    if((Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $wantedHash){throw}
   }
   if((Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $wantedHash){throw 'Saved assignment content differs from the source-derived plan'}
   $entry.lastVersion=$detail.version;$entry.step='SAVED';Save-ImportState
  }
  $complete=$faculty.unresolved -eq 0 -and $detail.lopChuaPhanCong.Count -eq 0 -and $detail.cacPhanCong.Count -eq $faculty.classes
  if($SubmitCompleteFaculties -and $complete){
   $entry.step='SUBMIT_INTENT';Save-ImportState
   try {
    $sent=Invoke-ShcnApi POST ($taskBase+'/phan-cong/'+$entry.draftId+'/gui-chuyen-vien') $token @{expectedVersion=$detail.version}
    Assert-ShcnResponse $sent @(200) 'Submit complete source-derived assignment list'
    $detail=$sent.Body;$entry.writes++
   }catch{
    $detail=Read-OwnedDetail $entry.draftId $token;Test-OwnedRoot $detail $entry
    if($detail.trangThai -cne 'DA_GUI_CHUYEN_VIEN' -or (Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $wantedHash){throw}
   }
   $entry.lastVersion=$detail.version;$entry.step='SUBMITTED';Save-ImportState
  }
  $results.Add(@{faculty=$code;draftId=$entry.draftId;status=$detail.trangThai;assigned=$detail.cacPhanCong.Count;unresolved=$faculty.unresolved;sourceSemesters=$faculty.sourceSemesters;totalOwnedWrites=$entry.writes})
 }
 $specialist=Get-ShcnToken '11088'
 $coverage=Invoke-ShcnApi GET ('/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc='+$SchoolYear) $specialist
 Assert-ShcnResponse $coverage @(200) 'Verify school-wide faculty coverage'
 $report=[ordered]@{package=$taskPackage;version=$taskVersion;schoolYear=$SchoolYear;semester=$Semester;recordedAtUtc=[DateTime]::UtcNow.ToString('o');results=$results.ToArray();coverage=$coverage.Body;httpEvents=$shcnHttpEvents.ToArray();migrationExecuted=$false;foundationWrites=0;authzWrites=0}
 $report|ConvertTo-Json -Depth 25|Set-Content -LiteralPath (Join-Path $taskOut 'apply-result.json') -Encoding utf8
 $results.ToArray()|ForEach-Object {[pscustomobject]$_}|Format-Table -AutoSize|Out-String|Write-Output
 Write-Output ('Completed native API import. Evidence: '+(Join-Path $taskOut 'apply-result.json'))
} finally {
 if($taskLocked){$taskMutex.ReleaseMutex()};$taskMutex.Dispose()
 Close-ShcnTask
}
