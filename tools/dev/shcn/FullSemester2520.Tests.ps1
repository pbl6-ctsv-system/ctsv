#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/FullSemester2520.Plan.ps1"
$checks=0
function Assert-True([bool]$Value){if(-not $Value){throw 'Fixture builder assertion failed.'};$script:checks++}
function Reject([scriptblock]$Action){$failed=$false;try{&$Action|Out-Null}catch{$failed=$true};Assert-True $failed}
$source=Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot '../../../src/main/java/pbl6/ctsv/shcn/shared/roster/SemesterRosterSql.java')
$cte=Get-Full2520RosterCte $source
Assert-True ($cte.Contains('h.id=@p1') -and $cte.Contains('he_thong_nguon_id=@p0') -and $cte.Contains('MAX(a.hp_dang_ky)>0') -and $cte.Contains('receiving_count=1') -and $cte.Contains("HT1"))
Reject {Get-Full2520RosterCte 'not the production roster'}
$section=[pscustomobject]@{ma_muc='TEXT';la_muc_he_thong=$false;cau_hinh_truong='[{"maTruong":"v","kieuDuLieu":"VAN_BAN","nguonDien":"NGUOI_NHAP"}]'}
$content=New-Full2520Content @($section) 'TEST' '2026-03-03';Assert-True $content.TEXT.v.Contains('MÔ PHỎNG DEV')
$system=[pscustomobject]@{ma_muc='DIEM_DANH';la_muc_he_thong=$true;cau_hinh_truong='[]'};Assert-True ((New-Full2520Content @($system) 'TEST' '2026-03-03').Count -eq 0)
function Row($id=1,$count=30){[pscustomobject]@{schedule_id=$id;minutes_id=$id;minutes_state='HOAN_TAT';document_ref='DEV-MOCK';mode='ONLINE';room=$null;meeting_date='2026-03-03';first_period=11;last_period=12;class_code="L$id";class_name="Class $id";teacher_name='Teacher';total=$count;present=$count;absent=0}}
$summary=New-Full2520Summary @((Row 1 30),(Row 2 20)) '1' 'DEV';Assert-True ($summary.tongSoLop -eq 2 -and $summary.tongSoSv -eq 50 -and $summary.tyLeThamDu -ceq '100.00' -and $summary.signing -ceq 'SIMULATED_NO_CA')
Reject {New-Full2520Summary @() '1' ''}
Reject {New-Full2520Summary @((Row 1),(Row 1)) '1' ''}
$invalid=Row;$invalid.present=29;Reject {New-Full2520Summary @($invalid) '1' ''}
$pending=Row;$pending.minutes_state='DANG_SOAN';Reject {New-Full2520Summary @($pending) '1' ''}
$noFile=Row;$noFile.document_ref=$null;Reject {New-Full2520Summary @($noFile) '1' ''}
$zero=New-Full2520Summary @((Row 1 0)) '1' '';Assert-True ($zero.tyLeThamDu -ceq '0.00')
[ordered]@{status='PASS';checks=$checks;databaseWrites=$false;caCalls=0}|ConvertTo-Json -Compress
