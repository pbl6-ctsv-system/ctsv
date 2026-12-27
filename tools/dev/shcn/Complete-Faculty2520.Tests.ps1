#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/RandomFaculty2520.Plan.ps1"
$passed=0
function Check([string]$Name,[scriptblock]$Body){&$Body;$script:passed++;Write-Output "PASS: $Name"}
function MustFail([scriptblock]$Body){$failed=$false;try{&$Body|Out-Null}catch{$failed=$true};if(-not $failed){throw 'Expected rejection'}}
function Classes {@([pscustomobject]@{class_code='1032004';faculty_code='101'},[pscustomobject]@{class_code='1032001';faculty_code='103'})}
function Candidates {@([pscustomobject]@{teacher_code='10001';faculty='101';selectable=$true},[pscustomobject]@{teacher_code='10002';faculty='103';selectable=$true},[pscustomobject]@{teacher_code='10003';faculty='103';selectable=$false})}
Check 'Only an existing selectable teacher in the matching faculty is chosen' {
 $p=New-RandomFaculty2520Plan (Classes) @() (Candidates) ([Random]::new(7))
 if($p.added.Count -ne 2 -or @($p.added|Where-Object {$_.faculty -ceq '101' -and $_.maGiaoVien -cne '10001'}).Count -or @($p.added|Where-Object {$_.faculty -ceq '103' -and $_.maGiaoVien -cne '10002'}).Count){throw 'Cross-faculty/ineligible teacher selected'}
}
Check 'Existing legacy teacher and provenance remain unchanged even after a faculty move' {
 $old=[pscustomobject]@{faculty='101';maLop='1032004';maGiaoVien='LEGACY';ghiChu='original source note'}
 $p=New-RandomFaculty2520Plan (Classes) @($old) (Candidates)
 $kept=@($p.lines|Where-Object maLop -CEQ '1032004')[0]
 if($p.added.Count -ne 1 -or $kept.maGiaoVien -cne 'LEGACY' -or $kept.ghiChu -cne 'original source note'){throw 'Existing legacy content changed'}
}
Check 'An empty same-faculty pool blocks completion' {MustFail {New-RandomFaculty2520Plan (Classes) @() @((Candidates)[0])}}
Check 'Classes outside the selected semester cannot be silently added by existing data' {
 MustFail {New-RandomFaculty2520Plan (Classes) @([pscustomobject]@{faculty='101';maLop='2026NEW';maGiaoVien='10001';ghiChu=$null}) (Candidates)}
}
Check 'Duplicate source classes are rejected' {$c=(Classes)[0];MustFail {New-RandomFaculty2520Plan @($c,$c) @() (Candidates)}}
Check 'Duplicate candidate codes require review' {$c=(Candidates)[0];MustFail {New-RandomFaculty2520Plan (Classes) @() @($c,$c)}}
Check 'Every new assignment identifies random DEV provenance' {
 $p=New-RandomFaculty2520Plan (Classes) @() (Candidates)
 if(@($p.added|Where-Object {$_.origin -cne 'DEV_RANDOM_SAME_FACULTY' -or $_.ghiChu -notmatch '2520.*DEV'}).Count){throw 'Missing random provenance'}
}
Check 'A saved content hash is stable and detects changed assignments' {
 $p=New-RandomFaculty2520Plan (Classes) @() (Candidates);$hash=Get-RandomFaculty2520Hash $p.lines
 if($hash -cne (Get-RandomFaculty2520Hash @($p.lines[1],$p.lines[0]))){throw 'Hash depends on row order'}
 $p.lines[0].maGiaoVien='OTHER';if($hash -ceq (Get-RandomFaculty2520Hash $p.lines)){throw 'Changed teacher not detected'}
}
Write-Output "$passed offline checks passed; no SQL/API calls."
