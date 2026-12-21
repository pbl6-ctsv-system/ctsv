#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('Check', 'Prepare', 'Browser')][string]$Action = 'Check',
    [switch]$ResumePreflight
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$devHome = Get-DevHome $root
$config = Read-DevConfig $devHome
$origin = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
$backend = (Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
$outputDirectory = Join-Path $root 'target/drl-109-dev-real'
$ledgerPath = Join-Path $devHome 'drl-class-smoke.json'
$roundsPath = '/api/ctsv/drl/quan-ly/dot'
$session = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
$token = $null
$adminSession = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
$adminToken = $null
if($ResumePreflight -and $Action -cne 'Browser') {throw 'ResumePreflight is only valid for the Browser action.'}

function Save-DrlClassLedger($Value) {
    $temporary = "$ledgerPath.tmp"
    [IO.File]::WriteAllText($temporary, (ConvertTo-Json -InputObject $Value -Depth 14), [Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temporary -Destination $ledgerPath -Force
}

function Write-DrlClassEvidence([string]$Name, $Value) {
    New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
    [IO.File]::WriteAllText((Join-Path $outputDirectory $Name), (ConvertTo-Json -InputObject $Value -Depth 12), [Text.UTF8Encoding]::new($false))
}

function Invoke-DrlClassHttp([string]$Path, [string]$Method = 'GET', $Body = $null, [string]$Key = '', [string]$Tag = '', [switch]$Platform) {
    $parameters = @{
        Uri = "$backend$Path"; Method = $Method; WebSession = $(if($Platform) {$adminSession} else {$session})
        MaximumRedirection = 0; TimeoutSec = 45; SkipHttpErrorCheck = $true; NoProxy = $true
        Headers = @{ Accept = 'application/json'; Origin = $origin }
        Verbose = $false; Debug = $false
    }
    $accessToken = if($Platform) {$adminToken} else {$token}
    if ($accessToken) { $parameters.Authentication = 'Bearer'; $parameters.Token = $accessToken }
    if ($Method -ne 'GET') { $parameters.Headers['X-CSRF-Protection'] = '1' }
    if ($Key) { $parameters.Headers['Idempotency-Key'] = $Key }
    if ($Tag) { $parameters.Headers['If-Match'] = $Tag }
    if ($null -ne $Body) {
        $parameters.ContentType = 'application/json'
        $parameters.Body = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $Body -Depth 12 -Compress))
    }
    try { $response = Invoke-WebRequest @parameters }
    catch { throw 'DEV HTTPS returned no response. Read the saved round and receipt before retrying a write.' }
    $value = $null
    if ($response.Content) {
        try {
            $text = if ($response.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($response.Content) } else { $response.Content }
            $value = ConvertFrom-Json -InputObject $text -AsHashtable
        } catch { throw "DEV HTTPS returned unusable JSON, HTTP $([int]$response.StatusCode)." }
    }
    if ([int]$response.StatusCode -notin @(200, 201, 202, 204)) {
        $code = if ($value) { $value['errorCode'] ?? $value['code'] } else { 'UNKNOWN' }
        if ($code -cnotmatch '^[A-Z][A-Z0-9_]{0,63}$') { $code = 'UNKNOWN' }
        throw "DEV operation rejected, HTTP $([int]$response.StatusCode), $code."
    }
    return @{Body=$value; Headers=$response.Headers; Status=[int]$response.StatusCode}
}

function Assert-DrlClassSource {
    $syncPath = '/api/ctsv/nen-tang/quan-tri/dong-bo'
    $overview = (Invoke-DrlClassHttp "$syncPath/tong-quan" -Platform).Body
    if (-not $overview['source']['configured'] -or $overview['source']['sourceCode'] -cne 'DEV-SIS-SYNC' -or
        $overview['readiness']['totalCount'] -ne 27 -or $overview['readiness']['readyCount'] -ne 27 -or
        $overview['readiness']['dirtyCount'] -ne 0 -or $overview['readiness']['runningCount'] -ne 0 -or
        $overview['readiness']['missingCount'] -ne 0 -or $overview['readiness']['errorCount'] -ne 0 -or
        @($overview['activeGroups']).Count -ne 0 -or -not $overview['readiness']['epochConsistent']) {
        throw 'The real DEV source must have 27 ready resources in one epoch and no active group.'
    }
    $personal = Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-personal-smoke.dpapi.json') | ConvertFrom-Json -AsHashtable
    if (-not $personal['sync'] -or $personal['sync']['state'] -cne 'SUCCESS' -or -not $personal['sync']['groupId']) {
        throw 'The verified REAL ALL synchronization receipt is missing.'
    }
    $group = (Invoke-DrlClassHttp "$syncPath/goi/$($personal['sync']['groupId'])" -Platform).Body
    if ($group['status'] -cne 'SUCCESS' -or $group['scope'] -cne 'ALL' -or
        $group['summary']['total'] -ne 27 -or $group['summary']['succeeded'] -ne 27) {
        throw 'The REAL synchronization receipt must show ALL SUCCESS 27/27.'
    }
    Write-DrlClassEvidence 'sync.json' @{
        capturedAt=[datetime]::UtcNow.ToString('o');instance='DEV2022';database='ctsv_dev';sourceCode='DEV-SIS-SYNC'
        sourceEpoch=$overview['readiness']['sourceEpoch']; readiness=$overview['readiness'];groupId=$group['groupId']
        groupStatus=$group['status'];scope=$group['scope'];summary=$group['summary']
        resources=@($overview['resources'] | ForEach-Object {
            [ordered]@{resource=$_['resource'];status=$_['status'];dirty=$_['dirty'];readEligible=$_['readEligible'];checkpoint=$_['checkpoint']}
        })
    }
    return $overview
}

function Assert-DrlClassSchoolRound {
    $school = (Invoke-DrlClassHttp "$roundsPath/10002").Body
    if ($school['roundCode'] -cne 'DRL-2510-01' -or $school['status'] -cne 'OPEN' -or
        $school['scope']['studentCount'] -ne 14287 -or $school['scope']['classCount'] -ne 396 -or $school['scope']['facultyCount'] -ne 9) {
        throw 'The school-wide round no longer matches the preserved OPEN baseline.'
    }
    return $school
}

function Get-DrlClassHash($Value) {
    $bytes=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $Value -Depth 32 -Compress))
    return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).ToLowerInvariant()
}

function ConvertTo-DrlClassInstant($Value) {
    if($Value -is [datetimeoffset]) {return $Value}
    if($Value -is [datetime]) {return [datetimeoffset]$Value}
    return [datetimeoffset]::Parse([string]$Value, [Globalization.CultureInfo]::InvariantCulture, [Globalization.DateTimeStyles]::RoundtripKind)
}

function Get-DrlClassPreservedState([string]$RoundId) {
    $round = (Invoke-DrlClassHttp "$roundsPath/$RoundId").Body
    $assignments = (Invoke-DrlClassHttp "$roundsPath/$RoundId/phan-cong").Body
    $index = (Invoke-DrlClassHttp "$roundsPath/$RoundId/danh-sach-xet/tong-hop").Body
    $schedule=[ordered]@{}
    foreach($key in @('selfStartAt','commonSelfDeadline','classStartAt','classDeadline')) {$schedule[$key]=$round['schedule'][$key]}
    $positions=[ordered]@{
        classes=@($assignments['classScopes'] | Sort-Object { [long]$_['classRoundId'] } | ForEach-Object {
            [ordered]@{classRoundId=$_['classRoundId'];facultyRoundId=$_['facultyRoundId'];evaluationClassId=$_['evaluationClassId'];
                ballotCount=$_['ballotCount'];advisorConfirmed=$_['advisorConfirmed'];advisorConfirmedAt=$_['advisorConfirmedAt'];
                leaderId=$_['leader']['assigned']['id'];advisorId=$_['advisor']['assigned']['id']}
        })
        faculties=@($assignments['facultyScopes'] | Sort-Object { [long]$_['facultyRoundId'] } | ForEach-Object {
            [ordered]@{facultyRoundId=$_['facultyRoundId'];facultyId=$_['facultyId'];representativeId=$_['representative']['assigned']['id']}
        })
    }
    $groups=@($index['groups'] | Sort-Object { [long]$_['evaluationClassId'] } | ForEach-Object {
        [ordered]@{evaluationClassId=$_['evaluationClassId'];facultyId=$_['facultyId'];studentIds=@($_['studentIds']);ballotIds=@($_['ballotIds'])}
    })
    $state=[ordered]@{
        roundId=$RoundId;roundCode=$round['roundCode'];status=$round['status'];semesterId=$round['semesterId'];formVersionId=$round['formVersionId']
        studentCount=$round['scope']['studentCount'];classCount=$round['scope']['classCount'];facultyCount=$round['scope']['facultyCount']
        scheduleHash=Get-DrlClassHash $schedule;assignmentHash=Get-DrlClassHash $positions;rosterHash=Get-DrlClassHash $groups
    }
    if($RoundId -ceq '3') {
        $roster=(Invoke-DrlClassHttp "$roundsPath/$RoundId/danh-sach-xet?page=0&size=100").Body
        if($roster['page']['totalElements'] -ne 1) {throw 'The old representative round must retain exactly one ballot.'}
        $state['rosterStateHash']=Get-DrlClassHash @($roster['items'] | ForEach-Object {
            [ordered]@{ballotId=$_['ballotId'];studentId=$_['studentId'];classRoundId=$_['classRoundId'];confirmed=$_['confirmed']}
        })
    }
    return $state
}

function Assert-DrlClassPreservedRounds($Ledger, [switch]$Capture) {
    Assert-DrlClassSchoolRound | Out-Null
    $current=@(Get-DrlClassPreservedState '10002';Get-DrlClassPreservedState '3')
    if(-not $Ledger['preservedRounds']) {
        if(-not $Capture) {throw 'Capture the preserved DEV baselines with Prepare before running browser writes.'}
        if($current[1]['status'] -cne 'OPEN') {throw 'The old representative round must remain OPEN.'}
        $Ledger['preservedRounds']=$current
        Save-DrlClassLedger $Ledger
    }
    if((Get-DrlClassHash $current) -cne (Get-DrlClassHash $Ledger['preservedRounds'])) {
        throw 'A preserved round schedule, assignment, roster or management state differs from its baseline.'
    }
    Write-DrlClassEvidence 'preserved-rounds.json' @{
        capturedAt=[datetime]::UtcNow.ToString('o');unchanged=$true;baseline=$Ledger['preservedRounds'];current=$current
        scope='Official management API: schedule, assignment IDs and flags, roster IDs; old representative confirmation flag'
    }
}

function Invoke-DrlClassPrepare($Ledger) {
    Assert-DrlClassSource | Out-Null
    Assert-DrlClassPreservedRounds $Ledger -Capture
    if (-not $Ledger['creation']) {
        $existing = (Invoke-DrlClassHttp "$roundsPath`?semesterId=18&page=0&size=100").Body
        if (@($existing['items']).Count -ne 0) { throw 'Semester 2520 already has a round outside this smoke ledger. Keep it unchanged.' }
        $now = [datetime]::UtcNow
        $Ledger['creation'] = @{
            requestId=[guid]::NewGuid().ToString()
            body=@{roundCode='DRL-2520-M2'; title='Đánh giá ĐRL học kỳ II năm học 2025–2026, lớp đại diện M2'; semesterId='18'; formVersionId='1'; schedule=@{
                selfStartAt=$now.AddMinutes(15).ToString('yyyy-MM-ddTHH:mm:ss.fffffffZ')
                commonSelfDeadline=$now.AddDays(1).ToString('yyyy-MM-ddTHH:mm:ss.fffffffZ')
                classStartAt=$now.AddDays(2).ToString('yyyy-MM-ddTHH:mm:ss.fffffffZ')
                classDeadline=$now.AddDays(3).ToString('yyyy-MM-ddTHH:mm:ss.fffffffZ')
            }}
        }
        $Ledger['rosterKey'] = [guid]::NewGuid().ToString()
        Save-DrlClassLedger $Ledger
    }
    if (-not $Ledger['roundId']) {
        $created = Invoke-DrlClassHttp $roundsPath 'POST' $Ledger['creation']['body'] $Ledger['creation']['requestId']
        $Ledger['roundId'] = $created.Body['roundId']
        Save-DrlClassLedger $Ledger
    }
    $roundId = $Ledger['roundId']
    $round = (Invoke-DrlClassHttp "$roundsPath/$roundId").Body
    if ($round['roundCode'] -cne 'DRL-2520-M2' -or $round['semesterId'] -cne '18' -or $roundId -ceq '10002') {
        throw 'The smoke round ledger does not match the approved separate semester.'
    }
    $index = (Invoke-DrlClassHttp "$roundsPath/$roundId/danh-sach-xet/tong-hop").Body
    $students = @($index['groups'] | ForEach-Object { $_['studentIds'] })
    if ($students.Count -eq 0) {
        $body = @{
            selection=@{mode='STUDENTS';studentIds=@('72','73','2','3','2322')}
            classAssignments=@{
                '12'=@{leaderStudentId='72';advisorStaffId='551'}
                '21'=@{leaderStudentId='2';advisorStaffId='551'}
                '82'=@{leaderStudentId='2322';advisorStaffId='551'}
            }
            facultyAssignments=@{'2'=@{representativeStaffId='45'};'3'=@{representativeStaffId='107'}}
        }
        Invoke-DrlClassHttp "$roundsPath/$roundId/danh-sach-xet/kiem-tra" 'POST' @{selection=$body.selection} | Out-Null
        Invoke-DrlClassHttp "$roundsPath/$roundId/danh-sach-xet" 'POST' $body $Ledger['rosterKey'] | Out-Null
        $index = (Invoke-DrlClassHttp "$roundsPath/$roundId/danh-sach-xet/tong-hop").Body
        $students = @($index['groups'] | ForEach-Object { $_['studentIds'] })
    }
    $actualIds=($students | Sort-Object) -join ','
    $expectedIds=(@('72','73','2','3','2322') | Sort-Object) -join ','
    if ($actualIds -cne $expectedIds) {
        throw 'The separate smoke roster differs from the five approved students.'
    }
    $assignments = Invoke-DrlClassHttp "$roundsPath/$roundId/phan-cong"
    if (@($assignments.Body['classScopes']).Count -ne 3 -or @($assignments.Body['facultyScopes']).Count -ne 2) {
        throw 'The separate smoke scope must remain three classes in two faculties.'
    }
    $Ledger['classes'] = @($assignments.Body['classScopes'] | ForEach-Object {
        @{classRoundId=$_['classRoundId'];evaluationClassId=$_['evaluationClassId']}
    })
    $Ledger['ballots'] = @($index['groups'] | ForEach-Object {
        $group=$_
        for($i=0;$i -lt @($group['studentIds']).Count;$i++) {
            @{studentId=$group['studentIds'][$i];ballotId=$group['ballotIds'][$i];evaluationClassId=$group['evaluationClassId']}
        }
    })
    Save-DrlClassLedger $Ledger
    if ($round['status'] -ceq 'DRAFT') {
        if ('open' -cnotin $assignments.Body['allowedActions']) { throw 'The approved separate round is not eligible to open.' }
        Invoke-DrlClassHttp "$roundsPath/$roundId/mo" 'POST' $null '' ([string]$assignments.Headers.ETag) | Out-Null
    }
    $round = (Invoke-DrlClassHttp "$roundsPath/$roundId").Body
    if ($round['status'] -cne 'OPEN') { throw 'The separate smoke round is not OPEN.' }
    Assert-DrlClassPreservedRounds $Ledger
    Write-DrlClassEvidence 'fixture.json' @{capturedAt=[datetime]::UtcNow.ToString('o');roundId=$roundId;roundCode='DRL-2520-M2';semesterId='18';status='OPEN';classes=$Ledger['classes'];ballots=$Ledger['ballots'];studentCount=5;classCount=3;facultyCount=2}
    Write-Output "Separate DEV fixture READY roundId=$roundId students=5 classes=3 faculties=2"
}

function Get-DrlClassResumeProof($Ledger) {
    $roundId=[string]$Ledger['roundId']
    if($roundId -cnotmatch '^[1-9][0-9]*$' -or $roundId -in @('3','10002')) {throw 'Resume requires the approved separate M2 round.'}
    $marker=Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-class-smoke-browser-started.json') | ConvertFrom-Json -AsHashtable
    if($marker['version'] -ne 1 -or $marker['roundId'] -cne $roundId -or $marker['phase'] -cne 'PREFLIGHT_OK') {throw 'Resume is only allowed before the first business write.'}
    $round=(Invoke-DrlClassHttp "$roundsPath/$roundId").Body
    foreach($key in @('selfStartAt','commonSelfDeadline','classStartAt','classDeadline')) {
        if((ConvertTo-DrlClassInstant $round['schedule'][$key]) -ne (ConvertTo-DrlClassInstant $Ledger['creation']['body']['schedule'][$key])) {
            throw 'The new round no longer has its original creation schedule; do not replay this smoke.'
        }
    }
    $index=(Invoke-DrlClassHttp "$roundsPath/$roundId/danh-sach-xet/tong-hop").Body
    $actual=@($index['groups'] | ForEach-Object {
        $group=$_
        for($i=0;$i -lt @($group['studentIds']).Count;$i++) {
            "$($group['evaluationClassId']):$($group['studentIds'][$i]):$($group['ballotIds'][$i])"
        }
    })
    $expected=@($Ledger['ballots'] | ForEach-Object {"$($_['evaluationClassId']):$($_['studentId']):$($_['ballotId'])"})
    if((($actual | Sort-Object) -join ',') -cne (($expected | Sort-Object) -join ',')) {throw 'The approved M2 roster IDs changed.'}
    $assignments=(Invoke-DrlClassHttp "$roundsPath/$roundId/phan-cong").Body
    if(@($assignments['classScopes']).Count -ne 3 -or @($assignments['facultyScopes']).Count -ne 2) {throw 'The approved M2 assignment scopes changed.'}
    $expectedLeaders=@{'12'='72';'21'='2';'82'='2322'}
    foreach($item in @($assignments['classScopes'])) {
        $classId=[string]$item['evaluationClassId']
        $original=@($Ledger['classes'] | Where-Object {$_['evaluationClassId'] -ceq $classId})
        if(-not $expectedLeaders.ContainsKey($classId) -or $original.Count -ne 1 -or $item['classRoundId'] -cne $original[0]['classRoundId'] -or
            $item['leader']['assigned']['id'] -cne $expectedLeaders[$classId] -or $item['advisor']['assigned']['id'] -cne '551') {
            throw 'An approved M2 leader, advisor or class-round ID changed.'
        }
    }
    $expectedRepresentatives=@{'2'='45';'3'='107'}
    foreach($item in @($assignments['facultyScopes'])) {
        $facultyId=[string]$item['facultyId']
        if(-not $expectedRepresentatives.ContainsKey($facultyId) -or $item['representative']['assigned']['id'] -cne $expectedRepresentatives[$facultyId]) {
            throw 'An approved M2 faculty representative changed.'
        }
    }
    $port=[int](Get-ItemPropertyValue -LiteralPath 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll' -Name TcpDynamicPorts)
    if($port -lt 1 -or $port -gt 65535) {throw 'The DEV2022 TCP port could not be verified.'}
    # Read-only verification. No fixture reset, cleanup, SQL UPDATE or hidden test database fallback.
    $query=@"
SET NOCOUNT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR SUSER_SNAME((SELECT owner_sid FROM sys.databases WHERE database_id=DB_ID()))<>SUSER_SNAME()
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 51000,'Unexpected DEV database or owner',1;
DECLARE @roundId bigint=$roundId;
IF NOT EXISTS(SELECT 1 FROM dbo.RLDot WHERE ID=@roundId AND HocKyID=18 AND BieuMauID=1 AND MaDot=N'DRL-2520-M2' AND TrangThai=1)
 THROW 51000,'Unexpected M2 round',1;
DECLARE @proof nvarchar(max)=(SELECT CONVERT(varchar(20),@roundId) AS roundId,
 (SELECT COUNT(*) FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId) AS ballotCount,
 (SELECT COUNT(*) FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLPhieu p ON p.ID=ct.PhieuID JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId) AS scoreDetailCount,
 (SELECT COUNT(*) FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId AND (p.XacNhanSV<>0 OR p.NgayXNSV IS NOT NULL OR p.XacNhanLop<>0 OR p.NgayXNLop IS NOT NULL OR p.TongDiemLopChot IS NOT NULL OR p.NguonDiemLopChot IS NOT NULL OR p.HanGiaHanSV IS NOT NULL)) AS changedBallotCount,
 (SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId) AS classCount,
 (SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId AND (l.NgayChotLop IS NOT NULL OR l.NgayLapHoSo IS NOT NULL OR l.XacNhanGVCN<>0 OR l.NgayXNGVCN IS NOT NULL OR l.NgayGuiKhoa IS NOT NULL OR l.NgayKhoaKy IS NOT NULL OR l.NgayXNCTSV IS NOT NULL)) AS changedClassCount,
 (SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a WHERE
  (a.loai_doi_tuong=N'RLPhieu' AND a.hanh_dong IN(N'DRL_SELF_DRAFT_SAVED',N'DRL_SELF_CONFIRMED',N'DRL_CLASS_SCORE_SAVED') AND EXISTS(SELECT 1 FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId AND a.doi_tuong_id=CONVERT(nvarchar(128),p.ID)))
  OR (a.loai_doi_tuong=N'RLLopDot' AND a.hanh_dong=N'RL_CHOT_LOP' AND EXISTS(SELECT 1 FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@roundId AND a.doi_tuong_id=CONVERT(nvarchar(128),l.ID)))) AS scoringAuditCount
FOR JSON PATH,WITHOUT_ARRAY_WRAPPER);
PRINT @proof;
"@
    $raw=& sqlcmd.exe -S "localhost,$port" -d 'ctsv_dev' -E -C -b -r 0 -w 65535 -Q $query
    if($LASTEXITCODE -ne 0) {throw 'Read-only DEV resume guard SQL failed.'}
    $proof=($raw -join '') | ConvertFrom-Json -AsHashtable
    if($proof['roundId'] -cne $roundId -or $proof['ballotCount'] -ne 5 -or $proof['scoreDetailCount'] -ne 0 -or
        $proof['changedBallotCount'] -ne 0 -or $proof['classCount'] -ne 3 -or $proof['changedClassCount'] -ne 0 -or $proof['scoringAuditCount'] -ne 0) {
        throw 'The M2 fixture is no longer pristine; targeted preflight resume is not allowed.'
    }
    $proof['capturedAt']=[datetime]::UtcNow.ToString('o')
    $proof['scheduleUnchanged']=$true
    $proof['rosterIdsUnchanged']=$true
    $proof['assignmentsUnchanged']=$true
    $proof['markerPhase']='PREFLIGHT_OK'
    Write-DrlClassEvidence 'resume-preflight.json' $proof
    return $proof
}

function Invoke-DrlClassBrowser($Ledger) {
    Assert-DrlClassSource | Out-Null
    Assert-DrlClassPreservedRounds $Ledger
    if (-not $Ledger['roundId'] -or @($Ledger['classes']).Count -ne 3 -or @($Ledger['ballots']).Count -ne 5) {
        throw 'Prepare the approved separate DEV fixture before running the browser smoke.'
    }
    $personal = Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-personal-smoke.dpapi.json') | ConvertFrom-Json -AsHashtable
    $advisor = Import-Clixml -LiteralPath (Join-Path $devHome 'drl105-advisor.clixml')
    $personas = Import-Clixml -LiteralPath (Join-Path $devHome 'drl101-personas.clixml')
    $manager = $personas['specialist']
    $passwords = @{advisor=$advisor.GetNetworkCredential().Password;manager=$manager.GetNetworkCredential().Password;denied=(Open-DevSecret $config.Accounts.specialist.Password)}
    $students = @()
    foreach($key in @('studentA','studentB')) {
        $record=$personal['profiles'][$key]
        $ballot=@($Ledger['ballots'] | Where-Object {$_['studentId'] -ceq $record['profileId']})
        $class=@($Ledger['classes'] | Where-Object {$_['evaluationClassId'] -ceq $ballot[0]['evaluationClassId']})
        if($ballot.Count -ne 1 -or $class.Count -ne 1) {throw 'A selected student no longer maps to exactly one smoke ballot and class.'}
        $students+=@{key=$key;username=$record['username'];studentId=$record['profileId'];ballotId=$ballot[0]['ballotId'];classRoundId=$class[0]['classRoundId']}
        $passwords[$key]=Open-DevSecret $record['passwordProtected']
    }
    $resumeProof=if($ResumePreflight) {Get-DrlClassResumeProof $Ledger} else {$null}
    $manifest=@{origin=$origin;backendOrigin=$backend;verifiedDatabase=@{instance='DEV2022';database='ctsv_dev'};roundId=$Ledger['roundId'];roundCode='DRL-2520-M2';creationSchedule=$Ledger['creation']['body']['schedule'];resumePreflight=[bool]$ResumePreflight;resumeProof=$resumeProof;classes=$Ledger['classes'];ballots=$Ledger['ballots'];students=$students;advisor=@{key='advisor';username=$advisor.UserName};manager=@{key='manager';username=$manager.UserName};denied=@{key='denied';username=$config.Accounts.specialist.Username};outputDir=$outputDirectory}
    $manifestPath=Join-Path $devHome 'drl-class-smoke-manifest.json'
    [IO.File]::WriteAllText($manifestPath,(ConvertTo-Json -InputObject $manifest -Depth 12),[Text.UTF8Encoding]::new($false))
    $saved=@{}
    foreach($name in @('CTSV_DRL_CLASS_DEV_MANIFEST','CTSV_DRL_CLASS_DEV_PASSWORDS','NODE_EXTRA_CA_CERTS')) {$saved[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
    try {
        $env:CTSV_DRL_CLASS_DEV_MANIFEST=$manifestPath
        $env:CTSV_DRL_CLASS_DEV_PASSWORDS=ConvertTo-Json -InputObject $passwords -Compress
        $env:NODE_EXTRA_CA_CERTS=Join-Path $devHome 'https-cert.pem'
        Push-Location (Join-Path $root 'frontend')
        try {& node 'e2e/drl/classroom-dev.mjs';$browserExit=$LASTEXITCODE} finally {Pop-Location}
        Assert-DrlClassPreservedRounds $Ledger
        if($browserExit -ne 0) {throw 'The REAL class browser smoke failed. Read its sanitized result and saved state before writing again.'}
    } finally {
        foreach($name in $saved.Keys) {[Environment]::SetEnvironmentVariable($name,$saved[$name],'Process')}
        $passwords.Clear()
    }
}

try {
    & (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
    $personas=Import-Clixml -LiteralPath (Join-Path $devHome 'drl101-personas.clixml')
    $credential=$personas['specialist']
    $issue=(Invoke-DrlClassHttp '/api/xac-thuc/dang-nhap' 'POST' @{username=$credential.UserName;password=$credential.GetNetworkCredential().Password}).Body
    $token=ConvertTo-SecureString $issue['accessToken'] -AsPlainText -Force
    $issue=$null
    $bootstrap=(Invoke-DrlClassHttp '/api/ctsv/nen-tang/toi/quyen-han').Body
    if('drl.round.manage' -cnotin $bootstrap['managementPermissions']['DRL']) {throw 'The saved DEV specialist lacks live round management permission.'}
    $adminIssue=(Invoke-DrlClassHttp '/api/xac-thuc/dang-nhap' 'POST' @{username=$config.Accounts.admin.Username;password=(Open-DevSecret $config.Accounts.admin.Password)} -Platform).Body
    $adminToken=ConvertTo-SecureString $adminIssue['accessToken'] -AsPlainText -Force
    $adminIssue=$null
    $adminBootstrap=(Invoke-DrlClassHttp '/api/ctsv/nen-tang/toi/quyen-han' -Platform).Body
    if('ctsv.sync.manage' -cnotin $adminBootstrap['platformPermissions']) {throw 'The canonical administrator lacks live source-read permission.'}
    if(Test-Path -LiteralPath $ledgerPath) {$ledger=Get-Content -Raw -LiteralPath $ledgerPath | ConvertFrom-Json -AsHashtable}
    else {$ledger=@{version=1;root=$root;roundId=$null;creation=$null;rosterKey=$null;classes=@();ballots=@();preservedRounds=$null}}
    if($ledger['version'] -ne 1 -or $ledger['root'] -cne $root) {throw 'The smoke ledger belongs to another checkout or version.'}
    switch($Action) {
        'Check' {Assert-DrlClassSource | Out-Null;Assert-DrlClassSchoolRound | Out-Null;Write-Output 'REAL SYNC ready27/27; school-wide round preserved OPEN.'}
        'Prepare' {Invoke-DrlClassPrepare $ledger}
        'Browser' {Invoke-DrlClassBrowser $ledger}
    }
} catch {
    Write-Error $_.Exception.Message
    exit 1
} finally {
    if($token) {
        $logoutToken=$token
        $token=$null
        try {Invoke-DrlClassHttp '/api/xac-thuc/dang-xuat' 'POST' | Out-Null} catch {Write-Warning 'DEV specialist logout could not be confirmed.'}
        $logoutToken.Dispose()
    }
    if($adminToken) {
        $logoutToken=$adminToken
        $adminToken=$null
        try {Invoke-DrlClassHttp '/api/xac-thuc/dang-xuat' 'POST' -Platform | Out-Null} catch {Write-Warning 'DEV administrator logout could not be confirmed.'}
        $logoutToken.Dispose()
    }
}
