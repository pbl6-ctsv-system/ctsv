#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('Check','Prepare','Browser','Verify',IgnoreCase=$false)][string]$Action='Check',[switch]$Resume)

function Select-DrlM2Classes($Candidates) {
    $eligible=@($Candidates | Where-Object {$_['ballotCount'] -ge 3 -and $_['leaderInRoster']} |
        Sort-Object {[long]$_['ballotCount']},{[long]$_['classRoundId']})
    $regular=@($eligible | Where-Object {-not $_['hasCombinedStudents']})
    if(-not $regular.Count){throw 'No regular class has three students and its assigned leader in the full roster.'}
    $combined=@($eligible | Where-Object {$_['hasCombinedStudents']})
    foreach($first in $regular){
        foreach($second in $combined){
            if($first['facultyId'] -cne $second['facultyId']){return @($first,$second)}
        }
    }
    throw 'No combined class with its assigned leader exists in another faculty.'
}

function Test-DrlM2PreflightOnly([string]$Action,$Classes) {
    if($Classes.Count){return $false}
    if($Action -ceq 'Check'){return $true}
    if($Action -ceq 'Prepare'){return $false}
    throw 'Run Prepare before Browser or Verify. No fixture is selected.'
}

function Assert-DrlM2Ledger($Value,[string]$Root,[string]$DatabaseGuid) {
    if($Value['version'] -ne 1 -or $Value['root'] -cne $Root -or $Value['databaseGuid'] -cne $DatabaseGuid){
        throw 'M2 ledger belongs to another checkout, version or database generation. Keep it for audit.'
    }
}

function Get-DrlM2ClassStudents($Groups,$Class) {
    $matches=@($Groups | Where-Object {$_['evaluationClassId'] -ceq $Class['evaluationClassId']})
    if($matches.Count -lt 1){throw 'Class roster index is missing.'}
    $studentIds=@($matches | ForEach-Object {$_['studentIds']})
    $uniqueIds=@($studentIds | Sort-Object -Unique)
    if($studentIds.Count -ne $uniqueIds.Count -or $uniqueIds.Count -ne $Class['ballotCount'] -or @($studentIds | Where-Object {$_ -cnotmatch '^[1-9][0-9]*$'}).Count){throw 'Class roster index membership is duplicated, invalid or incomplete.'}
    return ,$studentIds
}

Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Resume -and $Action -cne 'Browser'){throw 'Resume applies only to Browser.'}
$root=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$devHome=Get-DevHome $root
$config=Read-DevConfig $devHome
if($config.Root -cne $root){throw 'DEV checkout mismatch.'}
& (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
if($LASTEXITCODE -ne 0){throw 'Launcher preflight failed.'}
$origin=(Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
$backend=(Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
$rounds='/api/ctsv/drl/quan-ly/dot'
$users='/api/ctsv/nen-tang/quan-tri/nguoi-dung'
$output=Join-Path $root 'target/drl-111-dev-real'
$ledgerPath=Join-Path $devHome 'drl-m2-acceptance.dpapi.json'
$manifestPath=Join-Path $devHome $(if($Action -ceq 'Verify'){'drl-m2-verify-manifest.json'}else{'drl-m2-acceptance-manifest.json'})
$identityQuery=@'
SET NOCOUNT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR SUSER_SNAME((SELECT owner_sid FROM sys.databases WHERE database_id=DB_ID()))<>ORIGINAL_LOGIN()
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 51000,'Unexpected M2 DEV target/owner/marker',1;
SELECT CONVERT(varchar(36),database_guid) FROM sys.database_recovery_status WHERE database_id=DB_ID();
'@
$identity=& sqlcmd.exe -S ('tcp:127.0.0.1,'+(Get-Dev2022Port)) -d ctsv_dev -E -C -b -r 1 -h -1 -W -Q $identityQuery
if($LASTEXITCODE -ne 0){throw 'M2 database identity verification failed.'}
$databaseGuid=($identity -join '').Trim()
if($databaseGuid -cnotmatch '^[0-9A-Fa-f-]{36}$'){throw 'Database generation is missing.'}
$bootstrap=Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-v120-bootstrap.dpapi.json') | ConvertFrom-Json -AsHashtable
Assert-DrlM2Ledger $bootstrap $root $databaseGuid
if(Test-Path -LiteralPath $ledgerPath){$ledger=Get-Content -Raw -LiteralPath $ledgerPath | ConvertFrom-Json -AsHashtable}
else{$ledger=@{version=1;root=$root;databaseGuid=$databaseGuid;accounts=@{};keys=@{};classes=@();assignment=$null;protectedState=$null}}
Assert-DrlM2Ledger $ledger $root $databaseGuid
$sessions=[Collections.Generic.List[object]]::new()

function Save-DrlM2Ledger {
    $temporary="$ledgerPath.tmp"
    [IO.File]::WriteAllText($temporary,(ConvertTo-Json -InputObject $ledger -Depth 40),[Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temporary -Destination $ledgerPath -Force
}

function Invoke-DrlM2Http($Who,[string]$Path,[string]$Method='GET',$Body=$null,[string]$Key='',[string]$Tag='') {
    $parameters=@{Uri="$backend$Path";Method=$Method;WebSession=$Who.session;TimeoutSec=180;MaximumRedirection=0;SkipHttpErrorCheck=$true;NoProxy=$true;Verbose=$false;Debug=$false;Headers=@{Origin=$origin;Accept='application/json'}}
    if($Who.token){$parameters.Authentication='Bearer';$parameters.Token=$Who.token}
    if($Method -cne 'GET'){$parameters.Headers['X-CSRF-Protection']='1'}
    if($Key){$parameters.Headers['Idempotency-Key']=$Key}
    if($Tag){$parameters.Headers['If-Match']=$Tag}
    if($null -ne $Body){$parameters.ContentType='application/json';$parameters.Body=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $Body -Depth 30 -Compress))}
    try{$response=Invoke-WebRequest @parameters}catch{throw 'M2 HTTPS result unknown. Inspect the pending command and server state before retrying.'}
    $value=$null
    if($response.Content){
        try{$text=if($response.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($response.Content)}else{[string]$response.Content};$value=ConvertFrom-Json $text -AsHashtable}
        catch{throw "M2 response JSON unreadable, HTTP $([int]$response.StatusCode)."}
    }
    if([int]$response.StatusCode -notin @(200,201,204)){
        $code=if($value){$value['errorCode'] ?? $value['code']}else{'UNKNOWN'}
        if($code -cnotmatch '^[A-Z][A-Z0-9_]{0,63}$'){$code='UNKNOWN'}
        throw "M2 API rejected HTTP $([int]$response.StatusCode), $code."
    }
    return @{Body=$value;Status=[int]$response.StatusCode;Tag=[string]($response.Headers['ETag'] | Select-Object -First 1)}
}

function Open-DrlM2Session([string]$Username,[string]$Password) {
    $who=@{session=[Microsoft.PowerShell.Commands.WebRequestSession]::new();token=$null}
    $response=(Invoke-DrlM2Http $who '/api/xac-thuc/dang-nhap' 'POST' @{username=$Username;password=$Password}).Body
    $who.token=ConvertTo-SecureString $response['accessToken'] -AsPlainText -Force
    $sessions.Add($who)
    return $who
}

function Read-DrlM2All($Who,[string]$Path) {
    $items=@();$page=0
    do{
        $response=(Invoke-DrlM2Http $Who ($Path+$(if($Path.Contains('?')){'&'}else{'?'})+"page=$page&size=100")).Body
        $items+=@($response['items']);$page++
        if($response['page'].ContainsKey('hasNext')){$more=$response['page']['hasNext']}
        elseif($response['page'].ContainsKey('totalPages')){$more=$page -lt $response['page']['totalPages']}
        else{throw 'M2 collection has no pagination metadata.'}
    }while($more)
    return ,$items
}

function Get-DrlM2ProtectedState {
    $ids=@($ledger['classes'] | ForEach-Object {$_['classRoundId']})
    if($ids.Count -ne 2 -or @($ids | Where-Object {$_ -cnotmatch '^[1-9][0-9]*$'}).Count){throw 'Protected-state query needs exactly two verified class IDs.'}
    $selection=$ids -join ','
    $query=@"
SET NOCOUNT ON;
IF CONVERT(varchar(36),(SELECT database_guid FROM sys.database_recovery_status WHERE database_id=DB_ID()))<>'$databaseGuid' THROW 51000,'Database generation changed',1;
SELECT 'classes',LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT l.* FROM dbo.RLLopDot l WHERE l.ID NOT IN ($selection) ORDER BY l.ID FOR JSON PATH,INCLUDE_NULL_VALUES),N'')),2));
SELECT 'ballots',LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT p.* FROM dbo.RLPhieu p WHERE p.LopDotID NOT IN ($selection) ORDER BY p.ID FOR JSON PATH,INCLUDE_NULL_VALUES),N'')),2));
SELECT 'scores',LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT s.* FROM dbo.RLPhieuDiemCT s JOIN dbo.RLPhieu p ON p.ID=s.PhieuID WHERE p.LopDotID NOT IN ($selection) ORDER BY s.PhieuID,s.BieuMauCTID FOR JSON PATH,INCLUDE_NULL_VALUES),N'')),2));
SELECT 'faculties',LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT k.* FROM dbo.RLKhoaDot k ORDER BY k.ID FOR JSON PATH,INCLUDE_NULL_VALUES),N'')),2));
SELECT 'other-rounds',LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT d.* FROM dbo.RLDot d WHERE d.ID<>$($ledger['roundId']) ORDER BY d.ID FOR JSON PATH,INCLUDE_NULL_VALUES),N'')),2));
"@
    $result=& sqlcmd.exe -S ('tcp:127.0.0.1,'+(Get-Dev2022Port)) -d ctsv_dev -E -C -b -r 1 -h -1 -W -Q $query
    if($LASTEXITCODE -ne 0){throw 'Protected-state verification failed.'}
    $lines=@($result | Where-Object {$_ -match '\S'} | ForEach-Object {$_.Trim()})
    if($lines.Count -ne 5 -or @($lines | Where-Object {$_ -cnotmatch '^[a-z-]+ [0-9a-f]{64}$'}).Count){throw 'Protected-state output is invalid.'}
    return ($lines -join "`n")
}

function Get-DrlM2Account([string]$Tab,[string]$ProfileId,[string]$Code) {
    $name="$Tab`:$ProfileId"
    if($bootstrap['accounts'].ContainsKey($name)){$record=$bootstrap['accounts'][$name]}
    elseif($ledger['accounts'].ContainsKey($name)){$record=$ledger['accounts'][$name]}
    else{
        if($Action -cne 'Prepare'){throw 'Run Prepare once to provision the selected fixture accounts.'}
        if($Code -cnotmatch '^[0-9]{1,20}$'){throw 'Business account must use its source numeric code.'}
        $password=$Code
        $record=@{tab=$Tab;profileId=$ProfileId;username=$Code;passwordProtected=(Protect-DevSecret $password);accountId=$null;pending=$false}
        $password=$null;$ledger['accounts'][$name]=$record;$ledger['keys'][$name]=[guid]::NewGuid().ToString();Save-DrlM2Ledger
    }
    if($record['username'] -cne $Code){throw 'Source-code identity conflicts with saved account.'}
    if(-not $record['accountId']){
        if($Action -cne 'Prepare'){throw 'Account provisioning is pending; inspect it with Prepare.'}
        if($record['pending']){
            $proven=Resolve-DrlM2PendingAccount $Tab $ProfileId $Code
            $record['accountId']=$proven['accountId'];$record['pending']=$false;Save-DrlM2Ledger
        }else{
            $record['pending']=$true;Save-DrlM2Ledger
            $password=Open-DevSecret $record['passwordProtected']
            try{$created=(Invoke-DrlM2Http $admin "$users/tai-khoan" 'POST' @{tab=$Tab;profileId=$ProfileId;email=$null;initialPassword=$password;reason='DRL-111: tài khoản theo mã nguồn cho lớp đại diện2510'} $ledger['keys'][$name]).Body}finally{$password=$null}
            $proven=(Invoke-DrlM2Http $admin "$users/tai-khoan/$($created['accountId'])").Body
            Assert-DrlM2AccountLink $proven $Tab $ProfileId $Code
            $record['accountId']=$proven['accountId'];$record['pending']=$false;Save-DrlM2Ledger
        }
    }
    $current=(Invoke-DrlM2Http $admin "$users/tai-khoan/$($record['accountId'])").Body
    Assert-DrlM2AccountLink $current $Tab $ProfileId $Code
    return $record
}

function Assert-DrlM2AccountLink($Account,[string]$Tab,[string]$ProfileId,[string]$Code) {
    $matches=@($Account['profiles'] | Where-Object {$_['profileType'] -ceq $Tab -and $_['profileId'] -ceq $ProfileId -and $_['code'] -ceq $Code -and $_['authVerified'] -and $_['identityLinked']})
    if($Account['status'] -cne 'ACTIVE' -or $Account['username'] -cne $Code -or $matches.Count -ne 1){throw 'Account status, source-code username or verified profile linkage no longer matches.'}
}

function Resolve-DrlM2PendingAccount([string]$Tab,[string]$ProfileId,[string]$Code) {
    $profiles=Read-DrlM2All $admin "$users`?tab=$Tab&keyword=$Code"
    $matches=@($profiles | Where-Object {$_['tab'] -ceq $Tab -and $_['profileId'] -ceq $ProfileId -and $_['code'] -ceq $Code})
    if($matches.Count -ne 1 -or -not $matches[0]['accountId']){throw 'Pending account provisioning is not proven committed. Inspect the saved request before any new write.'}
    $account=(Invoke-DrlM2Http $admin "$users/tai-khoan/$($matches[0]['accountId'])").Body
    Assert-DrlM2AccountLink $account $Tab $ProfileId $Code
    return $account
}

function New-DrlM2Persona([string]$Key,[string]$Tab,[string]$Id,[string]$Code) {
    $record=Get-DrlM2Account $Tab $Id $Code
    $passwords[$Key]=Open-DevSecret $record['passwordProtected']
    $persona=@{key=$Key;username=$record['username'];profileId=$Id}
    $personas.Add($persona)
    return $persona
}

function Get-DrlM2RegularFacultyKey($Scopes,$Regular,$AdvisorId) {
    $scope=@($Scopes | Where-Object {$_['facultyRoundId'] -ceq $Regular['facultyRoundId']})
    if($scope.Count -ne 1){throw 'Regular class faculty mapping is ambiguous.'}
    $staff=$scope[0]['representative']['assigned']
    if(-not $staff -or $staff['id'] -ceq $AdvisorId){return $null}
    $accountKey="staff:$($staff['id'])"
    $account=$bootstrap['accounts'][$accountKey] ?? $ledger['accounts'][$accountKey]
    if(-not $account -or -not $account['accountId']){return $null}
    foreach($persona in $personas){
        if($persona['profileId'] -ceq $staff['id'] -and $persona['username'] -ceq $staff['code']){return $persona['key']}
    }
    return (New-DrlM2Persona 'regularFaculty' 'staff' $staff['id'] $staff['code']).key
}

try {
    try{$admin=Open-DrlM2Session $config.Accounts.admin.Username (Open-DevSecret $config.Accounts.admin.Password)}catch{throw "M2 launcher-admin login failed: $($_.Exception.Message)"}
    $managerAccount=@($bootstrap['accounts'].Values | Where-Object {$_['username'] -ceq $bootstrap['roles']['manager']})
    if($managerAccount.Count -ne 1){throw 'Expected one existing approved DRL specialist.'}
    try{$manager=Open-DrlM2Session $managerAccount[0]['username'] (Open-DevSecret $managerAccount[0]['passwordProtected'])}catch{throw "M2 bootstrap-specialist login failed: $($_.Exception.Message)"}
    $overview=(Invoke-DrlM2Http $admin '/api/ctsv/nen-tang/quan-tri/dong-bo/tong-quan').Body
    $readiness=$overview['readiness']
    if($overview['source']['sourceCode'] -cne 'DEV-SIS-SYNC' -or $readiness['readyCount'] -ne 27 -or $readiness['totalCount'] -ne 27 -or $readiness['dirtyCount'] -ne 0 -or $readiness['runningCount'] -ne 0 -or $readiness['missingCount'] -ne 0 -or $readiness['errorCount'] -ne 0 -or -not $readiness['epochConsistent'] -or @($overview['activeGroups']).Count){throw 'REAL source must be ready27/27 in one epoch without active work.'}
    $group=(Invoke-DrlM2Http $admin "/api/ctsv/nen-tang/quan-tri/dong-bo/goi/$($bootstrap['sync']['groupId'])").Body
    if($group['scope'] -cne 'ALL' -or $group['status'] -cne 'SUCCESS' -or $group['summary']['succeeded'] -ne 27){throw 'Bootstrap ALL27/27 receipt no longer validates.'}
    $roundId=[string]$bootstrap['rounds']['DRL-2510-01']['roundId']
    if($roundId -cnotmatch '^[1-9][0-9]*$'){throw 'Missing current school2510 round.'}
    $base="$rounds/$roundId"
    $round=(Invoke-DrlM2Http $manager $base).Body
    if($round['roundCode'] -cne 'DRL-2510-01' -or $round['status'] -cne 'OPEN' -or $round['scope']['studentCount'] -ne 14287 -or $round['scope']['classCount'] -ne 396 -or $round['scope']['facultyCount'] -ne 9){throw 'School2510 no longer matches the OPEN full-school baseline.'}
    $assignment=(Invoke-DrlM2Http $manager "$base/phan-cong").Body
    $index=(Invoke-DrlM2Http $manager "$base/danh-sach-xet/tong-hop").Body
    if(Test-DrlM2PreflightOnly $Action $ledger['classes']){
        Write-Output 'REAL DEV2022/ctsv_dev V120 source27/27; no DRL-111 fixture prepared. Use Prepare to select full classes.'
        return
    }
    if(-not @($ledger['classes']).Count){
        $candidates=foreach($class in $assignment['classScopes']){
            $classStudents=Get-DrlM2ClassStudents $index['groups'] $class
            $faculty=@($assignment['facultyScopes'] | Where-Object {$_['facultyRoundId'] -ceq $class['facultyRoundId']})
            if($faculty.Count -ne 1){throw 'Class faculty mapping is ambiguous.'}
            $class['facultyId']=$faculty[0]['facultyId']
            $class['leaderInRoster']=$class['leader']['assigned']['id'] -cin $classStudents
            $class
        }
        $ledger['classes']=@(Select-DrlM2Classes $candidates | ForEach-Object {@{classRoundId=$_['classRoundId'];evaluationClassId=$_['evaluationClassId'];facultyId=$_['facultyId'];facultyRoundId=$_['facultyRoundId'];hasCombinedStudents=$_['hasCombinedStudents'];studentCount=$_['ballotCount']}})
        $ledger['roundId']=$roundId
        $ledger['protectedState']=Get-DrlM2ProtectedState
        Save-DrlM2Ledger
    }
    if($ledger['roundId'] -cne $roundId){throw 'Selected school round differs from the saved ledger.'}
    if((Get-DrlM2ProtectedState) -cne $ledger['protectedState']){throw 'A class, ballot, score, faculty or other round outside the two selected classes changed.'}
    $combined=$ledger['classes'][1]
    $faculty=@($assignment['facultyScopes'] | Where-Object {$_['facultyRoundId'] -ceq $combined['facultyRoundId']})[0]
    $representative=$faculty['representative']['assigned']
    $current=Invoke-DrlM2Http $manager "$base/phan-cong/lop/$($combined['classRoundId'])"
    if($current.Body['advisor']['assigned']['id'] -cne $representative['id']){
        if($Action -cne 'Prepare'){throw 'Prepare must complete the approved advisor/faculty dual-role assignment.'}
        if($ledger['assignment'] -and $ledger['assignment']['pending']){throw 'Advisor reassignment outcome is unknown and GET has not proven it committed. Inspect before sending a new command.'}
        $options=Read-DrlM2All $manager "$base/phan-cong/lua-chon?role=ADVISOR&classRoundId=$($combined['classRoundId'])&advisorScope=ALL_FACULTIES"
        if(@($options | Where-Object {$_['id'] -ceq $representative['id']}).Count -ne 1){throw 'Assigned faculty representative is not an eligible advisor candidate for the selected class/semester.'}
        if(-not $current.Tag){throw 'Advisor reassignment is missing its required If-Match.'}
        $ledger['assignment']=@{classRoundId=$combined['classRoundId'];previousAdvisorId=$current.Body['advisor']['assigned']['id'];targetAdvisorId=$representative['id'];pending=$true};Save-DrlM2Ledger
        Invoke-DrlM2Http $manager "$base/phan-cong/lop/$($combined['classRoundId'])" 'PUT' @{leaderStudentId=$current.Body['leader']['assigned']['id'];advisorStaffId=$representative['id'];reason='DRL-111: phân công người kiêm GVCN và đại diện Khoa cho lớp đại diện2510'} '' $current.Tag | Out-Null
        $current=Invoke-DrlM2Http $manager "$base/phan-cong/lop/$($combined['classRoundId'])"
    }
    if($current.Body['advisor']['assigned']['id'] -cne $representative['id']){throw 'Dual-role assignment was not read back.'}
    if($Action -ceq 'Prepare' -and $ledger['assignment'] -and $ledger['assignment']['pending']){
        $ledger['assignment']['pending']=$false
        Save-DrlM2Ledger
    }
    $assignment=(Invoke-DrlM2Http $manager "$base/phan-cong").Body
    $passwords=@{}
    $personas=[Collections.Generic.List[object]]::new()
    $managerPersona=New-DrlM2Persona 'manager' 'staff' $managerAccount[0]['profileId'] $managerAccount[0]['username']
    $adminPersona=@{key='admin';username=$config.Accounts.admin.Username;profileId=$null};$personas.Add($adminPersona);$passwords['admin']=Open-DevSecret $config.Accounts.admin.Password
    $deniedPersona=@{key='denied';username=$config.Accounts.student.Username;profileId=$null};$personas.Add($deniedPersona);$passwords['denied']=Open-DevSecret $config.Accounts.student.Password
    $classes=@();$leaders=@();$advisors=@()
    for($i=0;$i -lt $ledger['classes'].Count;$i++){
        $chosen=$ledger['classes'][$i]
        $class=@($assignment['classScopes'] | Where-Object {$_['classRoundId'] -ceq $chosen['classRoundId']})[0]
        $roster=Read-DrlM2All $manager "$base/danh-sach-xet?evaluationClassId=$($chosen['evaluationClassId'])"
        if($roster.Count -ne $chosen['studentCount'] -or @($roster | Where-Object {$_['classRoundId'] -cne $chosen['classRoundId']}).Count){throw 'The full selected class roster changed.'}
        $leader=$class['leader']['assigned'];$advisor=$class['advisor']['assigned']
        $leaderPersona=New-DrlM2Persona "leader$i" 'student' $leader['id'] $leader['code'];$leaderPersona['classRoundId']=$class['classRoundId']
        $leaderBallot=@($roster | Where-Object {$_['studentId'] -ceq $leader['id']})
        if($leaderBallot.Count -ne 1){throw 'Selected leader is no longer in its full roster.'}
        $leaderPersona['ballotId']=$leaderBallot[0]['ballotId'];$leaderPersona['studentId']=$leader['id'];$leaders+=$leaderPersona
        $advisorPersona=New-DrlM2Persona "advisor$i" 'staff' $advisor['id'] $advisor['code'];$advisorPersona['classRoundId']=$class['classRoundId'];$advisors+=$advisorPersona
        $classes+=@{classRoundId=$class['classRoundId'];evaluationClassId=$chosen['evaluationClassId'];facultyId=$chosen['facultyId'];leaderKey=$leaderPersona.key;advisorKey=$advisorPersona.key;hasCombinedStudents=$chosen['hasCombinedStudents'];roster=@($roster | Sort-Object {$_['studentCode']},{[long]$_['ballotId']} | ForEach-Object {@{ballotId=$_['ballotId'];studentId=$_['studentId'];studentCode=$_['studentCode'];studentName=$_['studentName'];trainingClassName=$_['trainingClassName']}})}
    }
    $others=@($classes[0]['roster'] | Where-Object {$_['studentId'] -cne $leaders[0]['studentId']})
    if($others.Count -lt 2){throw 'The regular class needs two scenario students besides its leader.'}
    $students=@($leaders[0].Clone());$students[0]['scenario']='draft'
    foreach($entry in @(@{scenario='direct0';ballot=$others[0]},@{scenario='extension';ballot=$others[1]})){
        $ballot=$entry.ballot;$persona=New-DrlM2Persona $entry.scenario 'student' $ballot['studentId'] $ballot['studentCode']
        $persona['studentId']=$ballot['studentId'];$persona['ballotId']=$ballot['ballotId'];$persona['classRoundId']=$classes[0]['classRoundId'];$persona['scenario']=$entry.scenario;$students+=$persona
    }
    $facultyPersona=$advisors[1]
    $sourceHead=(& git -C $root rev-parse HEAD).Trim()
    if($LASTEXITCODE -ne 0 -or $sourceHead -cnotmatch '^[0-9a-f]{40}$'){throw 'Cannot identify the acceptance source HEAD.'}
    $regularFacultyKey=$null
    if($Action -cin @('Browser','Verify')){
        $regularFacultyKey=Get-DrlM2RegularFacultyKey $assignment['facultyScopes'] $ledger['classes'][0] $advisors[0]['profileId']
        if(-not $regularFacultyKey){Write-Warning 'Same-faculty pre-handover denial NOT VERIFIED. No separate representative account available.'}
    }
    # CheckLauncher already compared the backend build digest to the current checkout.
    $backendHash=(Get-Content -LiteralPath (Join-Path $devHome 'build-source.sha256') -Raw).Trim()
    $uiFiles=Get-ChildItem -LiteralPath (Join-Path $root 'frontend/src/features/drl') -Recurse -File | Sort-Object FullName
    $uiHashes=($uiFiles | ForEach-Object { $_.FullName+'='+(Get-FileHash -LiteralPath $_.FullName).Hash }) -join "`n"
    $applicationHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes("$backendHash`n$uiHashes")))
    $manifest=@{
        applicationHash=$applicationHash
        version=1;root=$root;databaseGuid=$databaseGuid;sourceHead=$sourceHead;sourceEpoch=$readiness['sourceEpoch']
        origin=$origin;backendOrigin=$backend;verifiedDatabase=@{instance='DEV2022';database='ctsv_dev'}
        roundId=$roundId;roundCode='DRL-2510-01';action=$Action;resume=[bool]$Resume;outputDir=$output
        classes=$classes;selectedClassRoundIds=@($classes | ForEach-Object {$_['classRoundId']})
        protectedRoundIds=@([string]$bootstrap['rounds']['DRL-2520-M2']['roundId'])
        students=$students;leaders=$leaders;advisors=$advisors;faculty=$facultyPersona
        manager=$managerPersona;admin=$adminPersona;denied=$deniedPersona;personas=@($personas)
        managerKey='manager';adminKey='admin';deniedKey='denied';facultyKey=$facultyPersona.key;regularFacultyKey=$regularFacultyKey
    }
    [IO.File]::WriteAllText($manifestPath,(ConvertTo-Json -InputObject $manifest -Depth 30),[Text.UTF8Encoding]::new($false))
    New-Item -ItemType Directory -Path $output -Force | Out-Null
    if($Action -ceq 'Prepare'){
        $summary=@{capturedAt=[datetime]::UtcNow.ToString('o');database='DEV2022/ctsv_dev';roundId=$roundId;roundCode='DRL-2510-01';source='REAL SIS ALL27/27';classes=@($classes | ForEach-Object {@{classRoundId=$_['classRoundId'];facultyId=$_['facultyId'];studentCount=@($_['roster']).Count;combined=$_['hasCombinedStudents']}});protectedStateUnchanged=$true;dualRoleVerified=$true;action=$Action}
        [IO.File]::WriteAllText((Join-Path $output 'prepare.json'),(ConvertTo-Json -InputObject $summary -Depth 10),[Text.UTF8Encoding]::new($false))
    }
    Write-Output "REAL DRL-111 fixture verified: $($classes.Count) full classes, $((@($classes[0]['roster']).Count)+(@($classes[1]['roster']).Count)) ballots; source27/27; other classes/rounds unchanged."
    if($Action -cin @('Check','Browser','Verify')){
        if($Action -ceq 'Browser'){
            $storage=Get-DevCloudinaryEnvironment $devHome
            foreach($name in @('CLOUDINARY_CLOUD_NAME','CLOUDINARY_API_KEY','CLOUDINARY_API_SECRET')){if([string]::IsNullOrWhiteSpace($storage[$name])){throw 'Configure REAL private file storage before Browser.'}}
            $storage.Clear()
        }
        $saved=@{}
        foreach($name in @('CTSV_DRL_M2_DEV_MANIFEST','CTSV_DRL_M2_DEV_PASSWORDS','NODE_EXTRA_CA_CERTS')){$saved[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
        try{
            $env:CTSV_DRL_M2_DEV_MANIFEST=$manifestPath;$env:CTSV_DRL_M2_DEV_PASSWORDS=ConvertTo-Json -InputObject $passwords -Compress;$env:NODE_EXTRA_CA_CERTS=Join-Path $devHome 'https-cert.pem'
            Push-Location (Join-Path $root 'frontend')
            try{& node 'e2e/drl/m2-dev.mjs';$browserExit=$LASTEXITCODE}finally{Pop-Location}
            if($browserExit -ne 0){throw "REAL M2 $Action failed. Inspect the sanitized report. Resume applies only to Browser."}
        }finally{foreach($name in $saved.Keys){[Environment]::SetEnvironmentVariable($name,$saved[$name],'Process')}}
        if((Get-DrlM2ProtectedState) -cne $ledger['protectedState']){throw 'Protected data outside the selected classes changed during the journey.'}
    }
} finally {
    if(Get-Variable passwords -ErrorAction SilentlyContinue){$passwords.Clear()}
    foreach($who in $sessions){if($who.token){try{Invoke-DrlM2Http $who '/api/xac-thuc/dang-xuat' 'POST' | Out-Null}catch{Write-Warning 'A runner session could not log out; inspect its expiry without repeating business writes.'}finally{$who.token.Dispose();$who.token=$null}}}
}
