#requires -Version 7.0
[CmdletBinding()]
param([ValidatePattern('^[0-9]{4}$')][string]$Semester='2520',[ValidatePattern('^[0-9]{4}-[0-9]{4}$')][string]$SchoolYear='2025-2026')
# A review export only: never fabricates teachers or writes effective SHCN assignments.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
try{
 Open-ShcnTarget
 $token=Get-ShcnToken '11088'
 $coverage=Invoke-ShcnApi GET ('/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc='+$SchoolYear) $token
 Assert-ShcnResponse $coverage @(200) 'Read current SHCN school-wide assignment coverage'
 Save-ShcnEvidence ('assignment-coverage-'+$Semester) $coverage.Body
 $source=@(Read-ShcnRows @'
SELECT l.ma class_code,f.ma faculty_code,p.ma_dinh_danh_ben_ngoai source_assignment_id,c.ma_cb teacher_code,
CASE WHEN c.id IS NOT NULL AND c.dang_hien_dien_nguon=1 AND c.don_vi_nguon_id=l.khoa_quan_ly_id
 AND COALESCE(TRIM(c.huu_tri_nguon),N'') IN(N'',N'0') AND COALESCE(TRIM(c.het_hieu_luc_nguon),N'') IN(N'',N'0')
 AND COALESCE(TRIM(c.ma_bo_phan_nguon),N'')<>N'990' THEN 1 ELSE 0 END teacher_eligible
FROM dbo.lop_sinh_hoat l
LEFT JOIN dbo.don_vi f ON f.id=l.khoa_quan_ly_id AND f.he_thong_nguon_id=l.he_thong_nguon_id AND f.dang_hien_dien_nguon=1
JOIN dbo.hoc_ky h ON h.he_thong_nguon_id=l.he_thong_nguon_id AND h.ma=@p1 AND h.dang_hien_dien_nguon=1
LEFT JOIN dbo.phan_cong_co_van_lop p ON p.lop_id=l.id AND p.hoc_ky_id=h.id AND p.he_thong_nguon_id=l.he_thong_nguon_id AND p.dang_hien_dien_nguon=1
LEFT JOIN dbo.can_bo c ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=l.he_thong_nguon_id
WHERE l.he_thong_nguon_id=@p0 AND l.dang_hien_dien_nguon=1 ORDER BY f.ma,l.ma
'@ @($shcnSourceId,$Semester))
 $rows=@()
 foreach($faculty in $coverage.Body.cacKhoa){foreach($classCode in $faculty.cacLopThieu){
  $matches=@($source|Where-Object {$_.class_code -ceq $classCode -and $_.faculty_code -ceq $faculty.maKhoa})
  $valid=@($matches|Where-Object teacher_eligible -EQ 1)
  $status=if($valid.Count -eq 1){'REVIEW_SOURCE_ASSIGNMENT'}elseif($valid.Count -gt 1){'AMBIGUOUS_SOURCE'}elseif(@($matches|Where-Object {$null -ne $_.teacher_code}).Count){'SOURCE_TEACHER_NOT_ELIGIBLE'}else{'MISSING_SOURCE_GVCN'}
  $rows+=[pscustomobject]@{school_year=$SchoolYear;semester=$Semester;faculty_code=$faculty.maKhoa;class_code=$classCode;source_teacher=$(if($valid.Count -eq 1){$valid[0].teacher_code}else{$null});status=$status;source_assignment_id=$(if($valid.Count -eq 1){$valid[0].source_assignment_id}else{$null})}
 }}
 $rows|Export-Csv -LiteralPath (Join-Path $shcnOut ('assignment-review-'+$Semester+'.csv')) -Encoding utf8BOM
 $summary=@{kind='READ_ONLY_REVIEW';schoolYear=$SchoolYear;semester=$Semester;classesRequiringShcnAssignment=$rows.Count;reviewableFromSis=@($rows|Where-Object status -CEQ 'REVIEW_SOURCE_ASSIGNMENT').Count;needsBusinessDecision=@($rows|Where-Object status -CNE 'REVIEW_SOURCE_ASSIGNMENT').Count;statuses=@($rows|Group-Object status|ForEach-Object {@{status=$_.Name;count=$_.Count}})}
 Save-ShcnEvidence ('assignment-review-'+$Semester) $summary
 $summary|ConvertTo-Json -Depth 6
}finally{Close-ShcnTask}
