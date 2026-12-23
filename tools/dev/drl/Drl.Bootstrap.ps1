#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('Check','Sync','Prepare')][string]$Action='Check')

Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$devHome=Get-DevHome $root
$config=Read-DevConfig $devHome
& (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
$backend=(Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
$origin=(Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
$users='/api/ctsv/nen-tang/quan-tri/nguoi-dung'
$grants='/api/ctsv/nen-tang/quan-tri/phan-quyen'
$sync='/api/ctsv/nen-tang/quan-tri/dong-bo'
$rounds='/api/ctsv/drl/quan-ly/dot'
$ledgerPath=Join-Path $devHome 'drl-v120-bootstrap.dpapi.json'
$output=Join-Path $root 'target/drl-v120-transition'
New-Item -ItemType Directory -Path $output -Force | Out-Null
$generationQuery=@'
SET NOCOUNT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR SUSER_SNAME((SELECT owner_sid FROM sys.databases WHERE database_id=DB_ID()))<>ORIGINAL_LOGIN()
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 51000,'Unexpected bootstrap database/owner/marker',1;
SELECT CONVERT(varchar(36),database_guid) FROM sys.database_recovery_status WHERE database_id=DB_ID();
'@
$generationLines=& sqlcmd.exe -S ('tcp:127.0.0.1,'+(Get-Dev2022Port)) -d ctsv_dev -E -C -b -r 1 -h -1 -W -Q $generationQuery
if($LASTEXITCODE -ne 0){throw 'Cannot verify the fresh DEV database identity.'}
$databaseGuid=($generationLines -join '').Trim()
if($databaseGuid -cnotmatch '^[0-9A-Fa-f-]{36}$'){throw 'Fresh DEV database identity is not usable.'}
if(Test-Path -LiteralPath $ledgerPath){$ledger=Get-Content -Raw -LiteralPath $ledgerPath | ConvertFrom-Json -AsHashtable}
else{$ledger=@{version=1;root=$root;databaseGuid=$databaseGuid;sync=$null;accounts=@{};keys=@{};rounds=@{};roles=@{};grantBodies=@{}}}
if($ledger['version'] -ne 1 -or $ledger['root'] -cne $root -or $ledger['databaseGuid'] -cne $databaseGuid){throw 'Bootstrap ledger checkout/version/database mismatch. Keep the old ledger for audit; do not replay it on another database.'}
$sessions=[Collections.Generic.List[object]]::new()
function Save-Ledger {
    $tmp="$ledgerPath.tmp"
    [IO.File]::WriteAllText($tmp,(ConvertTo-Json $ledger -Depth 30),[Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $tmp -Destination $ledgerPath -Force
}
function Key([string]$Name){
    if(-not $ledger['keys'].ContainsKey($Name)){$ledger['keys'][$Name]=[guid]::NewGuid().ToString();Save-Ledger}
    return $ledger['keys'][$Name]
}
function Http($Who,[string]$Path,[string]$Method='GET',$Body=$null,[string]$Idempotency='',[string]$Tag=''){
    $p=@{Uri="$backend$Path";Method=$Method;WebSession=$Who.session;TimeoutSec=180;MaximumRedirection=0;SkipHttpErrorCheck=$true;NoProxy=$true;Verbose=$false;Debug=$false;Headers=@{Origin=$origin;Accept='application/json'}}
    if($Who.token){$p.Authentication='Bearer';$p.Token=$Who.token}
    if($Method -cne 'GET'){$p.Headers['X-CSRF-Protection']='1'}
    if($Idempotency){$p.Headers['Idempotency-Key']=$Idempotency}
    if($Tag){$p.Headers['If-Match']=$Tag}
    if($null -ne $Body){$p.ContentType='application/json';$p.Body=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $Body -Depth 30 -Compress))}
    try{$r=Invoke-WebRequest @p}catch{throw 'Bootstrap HTTPS outcome unknown. Read state/receipt before retrying.'}
    $value=$null
    if($r.Content){
        try{$raw=if($r.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($r.Content)}else{[string]$r.Content};$value=ConvertFrom-Json $raw -AsHashtable}
        catch{throw "Bootstrap JSON unreadable (HTTP $([int]$r.StatusCode))."}
    }
    if([int]$r.StatusCode -notin @(200,201,202,204)){
        $code=if($value){$value['errorCode'] ?? $value['code']}else{'UNKNOWN'}
        if($code -cnotmatch '^[A-Z][A-Z0-9_]{0,63}$'){$code='UNKNOWN'}
        throw "Bootstrap API rejected HTTP $([int]$r.StatusCode), $code."
    }
    return @{Body=$value;Tag=[string]($r.Headers['ETag'] | Select-Object -First 1);Status=[int]$r.StatusCode}
}
function Login([string]$Username,[string]$Password){
    $who=@{session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();token=$null}
    $login=(Http $who '/api/xac-thuc/dang-nhap' 'POST' @{username=$Username;password=$Password}).Body
    $who.token=ConvertTo-SecureString $login['accessToken'] -AsPlainText -Force
    $sessions.Add($who);return $who
}
function Read-All($Who,[string]$Path){
    $items=@();$page=0
    do{
        $r=(Http $Who ($Path+$(if($Path.Contains('?')){'&'}else{'?'})+"page=$page&size=100")).Body
        $items+=@($r['items']);$page++
        if($r['page'].ContainsKey('hasNext')){$more=$r['page']['hasNext']}
        elseif($r['page'].ContainsKey('totalPages')){$more=$page -lt $r['page']['totalPages']}
        else{throw 'Bootstrap collection has no recognized pagination metadata.'}
    }while($more)
    return ,$items
}
function Provision([string]$Tab,[string]$ProfileId,[string]$Code){
    if($Code -cnotmatch '^[0-9]{1,20}$'){throw 'Business login must equal a numeric source student/staff code.'}
    $name="$Tab`:$ProfileId"
    if(-not $ledger['accounts'].ContainsKey($name)){
        $pw=$Code
        $ledger['accounts'][$name]=@{tab=$Tab;profileId=$ProfileId;username=$Code;passwordProtected=(Protect-DevSecret $pw);accountId=$null}
        $pw=$null;Save-Ledger
    }
    $record=$ledger['accounts'][$name]
    if($record['username'] -cne $Code){throw 'Source code changed after account preparation.'}
    if(-not $record['accountId']){
        $profiles=@((Read-All $admin "$users`?tab=$Tab&keyword=$Code") | Where-Object {$_['tab'] -ceq $Tab -and $_['profileId'] -ceq $ProfileId -and $_['code'] -ceq $Code})
        if($profiles.Count -gt 1){throw 'Existing source profile has multiple account links.'}
        if($profiles.Count -eq 1 -and $profiles[0]['accountId']){
            $accountResponse=Http $admin "$users/tai-khoan/$($profiles[0]['accountId'])"
            $account=$accountResponse.Body
            $link=@($account['profiles'] | Where-Object {$_['profileType'] -ceq $Tab -and $_['profileId'] -ceq $ProfileId -and $_['code'] -ceq $Code -and $_['authVerified'] -and $_['identityLinked']})
            if($account['status'] -cne 'ACTIVE' -or $account['username'] -cne $Code -or $link.Count -ne 1){throw 'Existing bootstrap account is not active or has changed.'}
            $password=Open-DevSecret $record['passwordProtected']
            try{
                Http $admin "$users/tai-khoan/$($profiles[0]['accountId'])/mat-khau" 'PUT' @{newPassword=$password;reason='DEV V125: đồng bộ mật khẩu theo mã nguồn'} '' $accountResponse.Tag | Out-Null
            }finally{$password=$null}
            $record['accountId']=$profiles[0]['accountId'];Save-Ledger
        }else{
            $password=Open-DevSecret $record['passwordProtected']
            try{$created=(Http $admin "$users/tai-khoan" 'POST' @{tab=$Tab;profileId=$ProfileId;email=$null;initialPassword=$password;reason='DEV V125: chuẩn bị tài khoản theo mã nguồn cho M1–M4'} (Key "account:$name")).Body}finally{$password=$null}
            if($created['username'] -cne $Code){throw 'Provisioning did not retain the source-code username.'}
            $record['accountId']=$created['accountId'];Save-Ledger
        }
    }
    $account=(Http $admin "$users/tai-khoan/$($record['accountId'])").Body
    $link=@($account['profiles'] | Where-Object {$_['profileType'] -ceq $Tab -and $_['profileId'] -ceq $ProfileId -and $_['code'] -ceq $Code -and $_['authVerified'] -and $_['identityLinked']})
    if($account['status'] -cne 'ACTIVE' -or $account['username'] -cne $Code -or $link.Count -ne 1){throw 'Saved bootstrap account is no longer active or has changed.'}
    return $record
}
function Assert-Source {
    $overview=(Http $admin "$sync/tong-quan").Body
    if(-not $overview['source']['configured'] -or $overview['source']['sourceCode'] -cne 'DEV-SIS-SYNC'){throw 'REAL DEV SIS source not configured.'}
    return $overview
}
function Sync-All {
    $overview=Assert-Source
    if(-not $ledger['sync']){
        if(@($overview['activeGroups']).Count){throw 'Another SYNC group is active.'}
        $ledger['sync']=@{reason=('DEV V120 bootstrap ALL '+[guid]::NewGuid());groupId=$null};Save-Ledger
    }
    $record=$ledger['sync']
    if(-not $record['groupId']){
        foreach($candidate in @($overview['activeGroups'])+@($overview['latestGroup'])){
            if(-not $candidate){continue};$detail=(Http $admin "$sync/goi/$($candidate['groupId'])").Body
            if($detail['reason'] -ceq $record['reason']){$record['groupId']=$detail['groupId'];break}
        }
        if(-not $record['groupId']){$record['groupId']=(Http $admin "$sync/goi" 'POST' @{scope='ALL';reason=$record['reason']} (Key 'sync-all')).Body['groupId']}
        Save-Ledger
    }
    $until=[datetime]::UtcNow.AddMinutes(25)
    do{$g=(Http $admin "$sync/goi/$($record['groupId'])").Body;if($g['status'] -notin @('PENDING','RUNNING')){break};Start-Sleep -Seconds 2}while([datetime]::UtcNow -lt $until)
    if($g['status'] -cne 'SUCCESS' -or $g['summary']['succeeded'] -ne 27){throw 'ALL SYNC has not completed SUCCESS27/27.'}
    $record['status']='SUCCESS';Save-Ledger
}
function Ensure-Round($Manager,[string]$SemesterCode,[string]$Code,[string]$FormId,[bool]$School){
    $semesters=Read-All $Manager "$rounds/hoc-ky?keyword=$SemesterCode"
    $match=@($semesters | Where-Object {$_['semesterCode'] -ceq $SemesterCode})
    if($match.Count -ne 1){throw 'Expected one current source semester.'}
    if(-not $ledger['rounds'].ContainsKey($Code)){
        $existing=(Http $Manager "$rounds`?semesterId=$($match[0]['semesterId'])&page=0&size=100").Body
        $existingMatches=@(@($existing['items']) | Where-Object {$_['roundCode'] -ceq $Code -or $_['code'] -ceq $Code})
        if($existingMatches.Count -gt 1){throw 'Semester has multiple rounds with the requested code.'}
        if($existingMatches.Count -eq 1){
            $ledger['rounds'][$Code]=@{roundId=$existingMatches[0]['roundId'];reusedExisting=$true};Save-Ledger
        }elseif(@($existing['items']).Count){
            throw 'Semester already has a round outside the new bootstrap ledger.'
        }else{
            $now=[datetime]::UtcNow
            $ledger['rounds'][$Code]=@{roundId=$null;createdByBootstrap=$true;body=@{roundCode=$Code;title=$(if($School){'ĐRL toàn trường kỳ '+$SemesterCode}else{'ĐRL lớp đại diện M2–M4 kỳ '+$SemesterCode});semesterId=$match[0]['semesterId'];formVersionId=$FormId;schedule=@{selfStartAt=$now.AddMinutes(5).ToString('o');commonSelfDeadline=$now.AddDays(30).ToString('o');classStartAt=$now.AddDays(31).ToString('o');classDeadline=$now.AddDays(60).ToString('o')}}};Save-Ledger
        }
    }
    $record=$ledger['rounds'][$Code]
    if(-not $record.ContainsKey('createdByBootstrap') -and -not $record.ContainsKey('reusedExisting')){$record['reusedExisting']=$true;Save-Ledger}
    if(-not $record['roundId']){$record['roundId']=(Http $Manager $rounds 'POST' $record['body'] (Key "round:$Code")).Body['roundId'];Save-Ledger}
    $id=$record['roundId'];$base="$rounds/$id"
    $index=(Http $Manager "$base/danh-sach-xet/tong-hop").Body
    if(-not @($index['groups']).Count){
        if(-not $record.ContainsKey('selection')){
            if($School){$record['selection']=@{mode='ALL_FILTERED';filter=@{}}}
            else{
                $available=(Http $Manager "$base/danh-sach-xet/tong-hop-lop?compact=true").Body
                $candidates=@($available['groups'] | Where-Object {@($_['studentIds']).Count -ge 2})
                $faculties=@($candidates | Group-Object {$_['facultyId']})
                if($faculties.Count -lt 2){throw 'Representative fixture needs at least two faculties.'}
                $first=@($faculties | Where-Object {$_.Count -ge 2} | Select-Object -First 1)
                if($first.Count -ne 1){throw 'Representative fixture needs two classes in one faculty.'}
                $second=@($faculties | Where-Object {$_.Name -cne $first[0].Name} | Select-Object -First 1)
                $groups=@($first[0].Group | Select-Object -First 2)+@($second[0].Group | Select-Object -First 1)
                if($groups.Count -ne 3){throw 'Three representative classes with at least two eligible students are required.'}
                $record['selection']=@{mode='STUDENTS';studentIds=@($groups | ForEach-Object {@($_['studentIds'] | Select-Object -First 2)})}
            };Save-Ledger
        }
        if(-not $record.ContainsKey('rosterBody')){
            $check=(Http $Manager "$base/danh-sach-xet/kiem-tra" 'POST' @{selection=$record['selection']}).Body
            $ca=@{};$fa=@{}
            foreach($c in $check['classScopes']){
                $leader=$c['suggestedLeader'];$advisor=$c['suggestedAdvisor']
                if(-not $leader){$leader=@((Http $Manager "$base/danh-sach-xet/lua-chon-phan-cong?role=LEADER&scopeId=$($c['evaluationClassId'])&page=0&size=1").Body['items'])[0]}
                if(-not $advisor){$advisor=@((Http $Manager "$base/danh-sach-xet/lua-chon-phan-cong?role=ADVISOR&scopeId=$($c['evaluationClassId'])&advisorScope=ALL_FACULTIES&page=0&size=1").Body['items'])[0]}
                if(-not $leader -or -not $advisor){throw 'Source does not provide a valid leader/advisor for every selected class.'}
                $ca[$c['evaluationClassId']]=@{leaderStudentId=$leader['id'];advisorStaffId=$advisor['id']}
            }
            foreach($f in $check['facultyScopes']){
                $person=$f['suggestedRepresentative']
                if(-not $person){$person=@((Http $Manager "$base/danh-sach-xet/lua-chon-phan-cong?role=REPRESENTATIVE&scopeId=$($f['facultyId'])&page=0&size=1").Body['items'])[0]}
                if(-not $person){throw 'Source does not provide a valid faculty representative.'}
                $fa[$f['facultyId']]=@{representativeStaffId=$person['id']}
            }
            $record['rosterBody']=@{selection=$record['selection'];classAssignments=$ca;facultyAssignments=$fa};Save-Ledger
        }
        Http $Manager "$base/danh-sach-xet" 'POST' $record['rosterBody'] (Key "roster:$Code") | Out-Null
    }
    $assignment=Http $Manager "$base/phan-cong"
    if($assignment.Body['status'] -ceq 'DRAFT'){
        if('open' -cnotin $assignment.Body['allowedActions']){throw 'Prepared round has invalid assignments or cannot open.'}
        if([string]::IsNullOrWhiteSpace($assignment.Tag)){throw 'Open-round preflight did not return its required If-Match tag.'}
        if($record.ContainsKey('openingPending') -and $record['openingPending']){throw 'Previous open-round request has no confirmed commit. Read the audit and round before an explicit new attempt.'}
        $record['openingPending']=$true;Save-Ledger
        Http $Manager "$base/mo" 'POST' $null '' $assignment.Tag | Out-Null
    }
    $round=(Http $Manager $base).Body
    if($round['status'] -cne 'OPEN'){throw 'Prepared round is not OPEN.'}
    $record['openingPending']=$false;Save-Ledger
    return $round
}
try{
    $admin=Login $config.Accounts.admin.Username (Open-DevSecret $config.Accounts.admin.Password)
    if($Action -ceq 'Sync'){Sync-All}
    $overview=Assert-Source
    if($Action -ceq 'Check'){
        [pscustomobject]@{source='DEV-SIS-SYNC';ready=$overview['readiness']['readyCount'];total=$overview['readiness']['totalCount'];ledgerPresent=(Test-Path -LiteralPath $ledgerPath)} | ConvertTo-Json
        return
    }
    if($Action -ceq 'Sync'){Write-Output 'REAL ALL SYNC SUCCESS27/27';return}
    $ready=$overview['readiness']
    if($ready['readyCount'] -ne 27 -or $ready['dirtyCount'] -ne 0 -or $ready['runningCount'] -ne 0 -or -not $ready['epochConsistent']){throw 'Run Sync to SUCCESS27/27 before Prepare.'}
    $units=Read-All $admin "$users/bo-loc?kind=units&keyword=120"
    $unit=@($units | Where-Object {$_['code'] -ceq '120'})
    if($unit.Count -ne 1){throw 'Expected one CTSV source unit code120.'}
    $people=Read-All $admin "$users`?tab=staff&unitId=$($unit[0]['id'])"
    foreach($p in $people | Where-Object {$_['employmentStatus'] -ceq 'WORKING' -and $_['code'] -cmatch '^[0-9]{1,20}$'}){Provision 'staff' $p['profileId'] $p['code'] | Out-Null}
    $deputies=Read-All $admin "$grants/nguoi-dung?roleCode=pho_truong_phong&moduleCode=DRL"
    $specialists=Read-All $admin "$grants/nguoi-dung?roleCode=cv_ctsv&moduleCode=DRL"
    $deputy=@($deputies | Where-Object {@($_['accountIds']).Count}) | Select-Object -First 1
    if(-not $deputy){throw 'Source CTSV staff must include a provisioned eligible deputy.'}
    $specialist=@($specialists | Where-Object {@($_['accountIds']).Count -and $_['userId'] -cne $deputy['userId']}) | Select-Object -First 1
    if(-not $deputy -or -not $specialist){throw 'Source CTSV staff must include a deputy and a distinct specialist.'}
    $managerRecord=$ledger['accounts']["staff:$($specialist['staffId'])"]
    $deputyRecord=$ledger['accounts']["staff:$($deputy['staffId'])"]
    if(-not $managerRecord -or -not $deputyRecord){throw 'Eligible management identities do not map to new ledger accounts.'}
    foreach($pair in @(@{role='cv_ctsv';person=$specialist},@{role='pho_truong_phong';person=$deputy})){
        $existing=Read-All $admin "$grants/cap-quyen?userId=$($pair.person['userId'])&roleCode=$($pair.role)&moduleCode=DRL&status=ACTIVE"
        if(-not $existing.Count){
            if(-not $ledger['grantBodies'].ContainsKey($pair.role)){
                $ledger['grantBodies'][$pair.role]=@{userId=$pair.person['userId'];roleCode=$pair.role;moduleCode='DRL';effectiveFrom=[datetime]::UtcNow.AddSeconds(-5).ToString('o');effectiveTo=$null;deniedPermissionCodes=@();confirmEmployment=$false;reason='DEV V120: vai trò kiểm thử M1–M4 từ hồ sơ CTSV còn công tác'};Save-Ledger
            }
            Http $admin "$grants/cap-quyen" 'POST' $ledger['grantBodies'][$pair.role] (Key "grant:$($pair.role)") | Out-Null
        }
    }
    $ledger['roles']=@{manager=$managerRecord['username'];deputy=$deputyRecord['username']};Save-Ledger
    $cred=[PSCredential]::new($managerRecord['username'],(ConvertTo-SecureString (Open-DevSecret $managerRecord['passwordProtected']) -AsPlainText -Force))
    & (Join-Path $PSScriptRoot 'Drl.Forms.ps1') -Action Apply -SpecialistCredential $cred
    $manager=Login $managerRecord['username'] (Open-DevSecret $managerRecord['passwordProtected'])
    $forms=(Http $manager '/api/ctsv/drl/quan-ly/bieu-mau?formCode=RL2120&page=0&size=100').Body
    $form=@($forms['items'] | Where-Object {$_['formVersion'] -eq 1})
    if($form.Count -ne 1){throw 'RL2120 v1 is not unique.'}
    $school=Ensure-Round $manager '2510' 'DRL-2510-01' $form[0]['formVersionId'] $true
    if($school['scope']['studentCount'] -ne 14287 -or $school['scope']['classCount'] -ne 396 -or $school['scope']['facultyCount'] -ne 9){throw 'School2510 roster differs from the verified source baseline.'}
    $sample=Ensure-Round $manager '2520' 'DRL-2520-M2' $form[0]['formVersionId'] $false
    $sampleRecord=$ledger['rounds']['DRL-2520-M2']
    if($sampleRecord['reusedExisting']){
        if($sample['scope']['studentCount'] -lt 1 -or $sample['scope']['classCount'] -ne 3 -or $sample['scope']['facultyCount'] -ne 2){throw 'Reused Representative2520 scope must contain students in three classes across two faculties.'}
    }elseif($sample['scope']['studentCount'] -ne 6 -or $sample['scope']['classCount'] -ne 3 -or $sample['scope']['facultyCount'] -ne 2){throw 'Representative2520 scope must be six students/three classes/two faculties.'}
    $sampleBase="$rounds/$($sample['roundId'])"
    $ballots=Read-All $manager "$sampleBase/danh-sach-xet"
    foreach($p in $ballots){Provision 'student' $p['studentId'] $p['studentCode'] | Out-Null}
    $assigned=(Http $manager "$sampleBase/phan-cong").Body
    foreach($c in $assigned['classScopes']){$p=$c['leader']['assigned'];Provision 'student' $p['id'] $p['code'] | Out-Null}
    $staff=@($assigned['classScopes'] | ForEach-Object {$_['advisor']['assigned']})+@($assigned['facultyScopes'] | ForEach-Object {$_['representative']['assigned']})
    foreach($p in $staff | Sort-Object {$_['id']} -Unique){Provision 'staff' $p['id'] $p['code'] | Out-Null}
    $personas=foreach($account in $ledger['accounts'].Values){
        $roles=@()
        if($account['username'] -ceq $managerRecord['username']){$roles+='cv_ctsv'}
        if($account['username'] -ceq $deputyRecord['username']){$roles+='pho_truong_phong'}
        if($account['tab'] -ceq 'student'){
            $roles+='sinh_vien'
            if(@($assigned['classScopes'] | Where-Object {$_['leader']['assigned']['id'] -ceq $account['profileId']}).Count){$roles+='lop_truong'}
        }else{
            if(@($assigned['classScopes'] | Where-Object {$_['advisor']['assigned']['id'] -ceq $account['profileId']}).Count){$roles+='gvcn'}
            if(@($assigned['facultyScopes'] | Where-Object {$_['representative']['assigned']['id'] -ceq $account['profileId']}).Count){$roles+='khoa'}
        }
        [ordered]@{username=$account['username'];profileType=$account['tab'];profileId=$account['profileId'];roles=$roles}
    }
    ConvertTo-Json -InputObject @($personas) -Depth 5 | Set-Content -LiteralPath (Join-Path $output 'bootstrap-personas.json') -Encoding utf8
    $evidence=@{database='DEV2022/ctsv_dev';source='REAL SIS ALL27/27';capturedAt=[datetime]::UtcNow.ToString('o');school=@{roundId=$school['roundId'];status=$school['status'];scope=$school['scope']};sample=@{roundId=$sample['roundId'];status=$sample['status'];scope=$sample['scope']};provisionedAccounts=$ledger['accounts'].Count;preparedOnly=$true;signingImplemented=$false}
    $evidence | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $output 'bootstrap.json') -Encoding utf8
    Write-Output 'REAL DEV data READY: school2510 OPEN and representative2520 OPEN; accounts use source codes. Read private ledger for credentials.'
}finally{
    foreach($s in $sessions){if($s.token){try{Http $s '/api/xac-thuc/dang-xuat' 'POST' | Out-Null}finally{$s.token.Dispose();$s.token=$null}}}
}
