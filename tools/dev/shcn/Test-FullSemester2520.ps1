#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$out=Join-Path $shcnRoot 'target/shcn-full2520-20261227'
$people=@(@{user='11317';faculty='101'},@{user='10222';faculty='102'},@{user='10046';faculty='103'},@{user='11280';faculty='105'},@{user='10106';faculty='106'},@{user='10043';faculty='107'},@{user='10966';faculty='110'},@{user='10050';faculty='118'},@{user='10045';faculty='121'})
$checks=[Collections.Generic.List[object]]::new()
function Get-Check([string]$User,[string]$Path,[int[]]$Status=@(200)){
 $token=Get-ShcnToken $User;$watch=[Diagnostics.Stopwatch]::StartNew()
 $result=Invoke-ShcnApi GET $Path $token
 Assert-ShcnResponse $result $Status 'Full2520 read check'
 $checks.Add(@{username=$User;path=$Path;status=$result.Status;ms=$watch.ElapsedMilliseconds})
 return $result.Body
}
try{
 Open-ShcnTarget
 $progress=Get-Check '11088' '/api/shcn/dot-sinh-hoat/10071/tiep-nhan-bao-cao-khoa'
 if($progress['soKhoaDaGui'] -ne 9){throw 'Specialist must receive all nine faculty reports.'}
 $inbox=Get-Check '11088' '/api/shcn/dot-sinh-hoat/10071/kien-nghi?page=0&size=25'
 if($inbox['totalElements'] -ne 791){throw 'Expected 791 existing plus seeded original recommendations.'}
 foreach($person in $people){
  $report=Get-Check $person.user ('/api/shcn/dot-sinh-hoat/10071/bao-cao-khoa?maKhoa='+$person.faculty)
  if($report['trangThai'] -cne 'HOAN_TAT_DA_GUI_CTSV' -or $report['maThuKyKhoa'] -cne $person.user -or $report['mucITongHop']['tongSoLop'] -lt 1){throw 'Secretary must read the completed report of the exact assigned faculty.'}
  if($report['mucITongHop'].Contains('fixture') -or $report['mucITongHop'].Contains('synthetic') -or $report['mucITongHop'].Contains('signing')){throw 'Internal fixture labels must not expand the Summary API schema.'}
  $flags=Get-Check $person.user '/api/shcn/lich-cua-toi/quyen'
  if(-not $flags['baoCaoKhoa'] -or -not $flags['bienBanLop']){throw 'Secretary menu capabilities are incomplete.'}
  [void](Get-Check '11088' ('/api/shcn/dot-sinh-hoat/10071/bao-cao-khoa?maKhoa='+$person.faculty))
 }
 [void](Get-Check '11317' '/api/shcn/dot-sinh-hoat/10071/bao-cao-khoa?maKhoa=102' @(404))
 $classList=Get-Check '101210006' '/api/shcn/bien-ban-lop?dotId=10071&page=0&size=25'
 if(@($classList['items']).Count -lt 1 -or @($classList['items']|Where-Object {$_['trangThai'] -cne 'HOAN_TAT'}).Count){throw 'A source class leader must see completed class minutes.'}
 $real=Get-Check '118200144' '/api/shcn/bien-ban-lop/16/ho-so-ky'
 if($real['trangThai'] -cne 'HOAN_TAT' -or -not $real['tepHoanTat']['ready']){throw 'The existing completed signed minutes must remain available.'}
 $result=[ordered]@{status='PASS';round=10071;receivedFaculties=$progress['soKhoaDaGui'];recommendations=$inbox['totalElements'];secretaryAccounts=9;checks=$checks.ToArray();existingSignedMinutesPreserved=$true;caCalls=0;fixtureMode='SIMULATED_NO_CA'}
 $result|ConvertTo-Json -Depth 10|Set-Content -Encoding utf8 (Join-Path $out 'http-verification.json')
 [ordered]@{status='PASS';httpChecks=$checks.Count;receivedFaculties=9;recommendations=$inbox['totalElements'];caCalls=0}|ConvertTo-Json -Compress
}finally{Close-ShcnTask}
