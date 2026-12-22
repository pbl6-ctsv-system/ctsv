#requires -Version 7.0
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$source=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'Drl.M2.Acceptance.ps1')
$tokens=$parseErrors=$null
$ast=[Management.Automation.Language.Parser]::ParseInput($source,[ref]$tokens,[ref]$parseErrors)
if($parseErrors.Count){throw 'Runner does not parse.'}
foreach($definition in $ast.EndBlock.Statements | Where-Object {$_ -is [Management.Automation.Language.FunctionDefinitionAst]}){. ([scriptblock]::Create($definition.Extent.Text))}
$candidates=@(
    @{classRoundId='8';facultyId='1';ballotCount=2;hasCombinedStudents=$false;leaderInRoster=$true},
    @{classRoundId='9';facultyId='1';ballotCount=3;hasCombinedStudents=$false;leaderInRoster=$false},
    @{classRoundId='10';facultyId='1';ballotCount=4;hasCombinedStudents=$false;leaderInRoster=$true},
    @{classRoundId='11';facultyId='1';ballotCount=3;hasCombinedStudents=$true;leaderInRoster=$true},
    @{classRoundId='12';facultyId='2';ballotCount=5;hasCombinedStudents=$true;leaderInRoster=$true}
)
$chosen=@(Select-DrlM2Classes $candidates)
if((@($chosen | ForEach-Object {$_['classRoundId']}) -join ',') -cne '10,12'){throw 'Must choose a full regular class with three scenario students and a merged class in a different faculty; both leaders must be in the roster.'}
Write-Output 'PASS minimal full regular/merged classes in two faculties'
$alternative=$candidates[0..3]+@(@{classRoundId='13';facultyId='2';ballotCount=5;hasCombinedStudents=$false;leaderInRoster=$true})
$chosen=@(Select-DrlM2Classes $alternative)
if($chosen[0]['classRoundId'] -cne '13' -or $chosen[1]['classRoundId'] -cne '11'){throw 'A second regular class provides the only valid pair in two faculties.'}
Write-Output 'PASS try the next regular class when the smallest cannot be paired'
$failed=$false
try{Select-DrlM2Classes @($candidates | Where-Object {$_['facultyId'] -ceq '1'}) | Out-Null}catch{$failed=$_.Exception.Message -like 'No combined class*'}
if(-not $failed){throw 'A fixture with no combined class in another faculty must be rejected.'}
Write-Output 'PASS reject incomplete representative coverage'
if(-not (Test-DrlM2PreflightOnly 'Check' @()) -or (Test-DrlM2PreflightOnly 'Prepare' @())){throw 'Only Check may stop at preflight without a fixture.'}
Write-Output 'PASS Check may stop at preflight and Prepare proceeds to selection'
foreach($mode in 'Browser','Verify'){
    $failed=$false
    try{Test-DrlM2PreflightOnly $mode @() | Out-Null}catch{$failed=$_.Exception.Message -like 'Run Prepare*'}
    if(-not $failed){throw "$mode without a fixture must fail instead of succeeding with zero cases."}
}
Write-Output 'PASS Browser (including Resume) and Verify require a prepared fixture'
foreach($mode in 'Check','Prepare','Browser','Verify'){
    if(Test-DrlM2PreflightOnly $mode $chosen){throw "$mode must verify the full prepared fixture."}
}
Write-Output 'PASS all actions verify a prepared fixture'
Assert-DrlM2Ledger @{version=1;root='checkout';databaseGuid='generation-A'} 'checkout' 'generation-A'
Write-Output 'PASS allow the exact checkout/database generation'
foreach($bad in @(@{version=2;root='checkout';databaseGuid='generation-A'},@{version=1;root='other';databaseGuid='generation-A'},@{version=1;root='checkout';databaseGuid='generation-B'})){
    $failed=$false
    try{Assert-DrlM2Ledger $bad 'checkout' 'generation-A'}catch{$failed=$_.Exception.Message -like 'M2 ledger belongs*'}
    if(-not $failed){throw 'Cross-checkout/version/database-generation ledger must be rejected before any writes.'}
}
Write-Output 'PASS reject stale/cross-checkout ledgers before writes'
$admin=@{};$users='/users';$script:readCalls=0;$script:httpCalls=0
$script:profileRows=@()
$script:accountBody=@{accountId='test-account';status='ACTIVE';username='100001';profiles=@(@{profileType='student';profileId='11';code='100001';authVerified=$true;identityLinked=$true})}
function Read-DrlM2All($Who,[string]$Path){$script:readCalls++;return ,$script:profileRows}
function Invoke-DrlM2Http($Who,[string]$Path,[string]$Method='GET'){
    if($Method -cne 'GET' -or $Path -cne '/users/tai-khoan/test-account'){throw 'Pending reconciliation must perform only the expected account GET.'}
    $script:httpCalls++;return @{Body=$script:accountBody}
}
$failed=$false
try{Resolve-DrlM2PendingAccount 'student' '11' '100001' | Out-Null}catch{$failed=$_.Exception.Message -like 'Pending account provisioning is not proven*'}
if(-not $failed -or $script:httpCalls -ne 0){throw 'An unproven pending create must stop without a POST or account lookup.'}
Write-Output 'PASS pending unproven create stops without retry'
$script:profileRows=@(@{tab='student';profileId='11';code='100001';accountId='test-account'})
$resolved=Resolve-DrlM2PendingAccount 'student' '11' '100001'
if($resolved['accountId'] -cne 'test-account' -or $script:httpCalls -ne 1){throw 'Pending commit requires source profile and account linkage proof through GET.'}
Write-Output 'PASS pending commit resolves through source/account reads'
$script:accountBody['profiles'][0]['identityLinked']=$false
$failed=$false
try{Resolve-DrlM2PendingAccount 'student' '11' '100001' | Out-Null}catch{$failed=$_.Exception.Message -like 'Account status*'}
if(-not $failed){throw 'A username match without verified identity linkage cannot resolve a pending create.'}
Write-Output 'PASS pending commit rejects an unverified profile linkage'
$splitGroups=@(@{evaluationClassId='22';studentIds=@('101','102')},@{evaluationClassId='22';studentIds=@('103')},@{evaluationClassId='23';studentIds=@('999')})
$splitClass=@{evaluationClassId='22';ballotCount=3}
$classStudents=Get-DrlM2ClassStudents $splitGroups $splitClass
if(($classStudents -join ',') -cne '101,102,103'){throw 'A full class split across curriculum/cohort groups must preserve all student memberships.'}
Write-Output 'PASS combine roster groups of the same evaluation class'
foreach($badGroups in @(
    @{groups=@(@{evaluationClassId='22';studentIds=@('101','102')},@{evaluationClassId='22';studentIds=@('102')})},
    @{groups=@(@{evaluationClassId='22';studentIds=@('101','102')})},
    @{groups=@(@{evaluationClassId='23';studentIds=@('101','102','103')})}
)){
    $failed=$false
    try{Get-DrlM2ClassStudents $badGroups['groups'] $splitClass | Out-Null}catch{$failed=$_.Exception.Message -like 'Class roster index*'}
    if(-not $failed){throw 'Duplicate, incomplete or wrong-class roster membership must be rejected.'}
}
Write-Output 'PASS reject duplicate incomplete or missing class roster groups'
$regular=@{facultyRoundId='10'}
$scopes=@(
    @{facultyRoundId='20';representative=@{assigned=@{id='21';code='200021'}}},
    @{facultyRoundId='10';representative=@{assigned=@{id='11';code='200011'}}}
)
$bootstrap=@{accounts=@{}}
$ledger=@{accounts=@{}}
$personas=[Collections.Generic.List[object]]::new()
function New-DrlM2Persona($Key,$Tab,$Id,$Code) {
    if($Tab -cne 'staff' -or $Id -cne '11' -or $Code -cne '200011'){throw 'Wrong faculty persona.'}
    return @{key=$Key}
}
if($null -ne (Get-DrlM2RegularFacultyKey $scopes $regular '12')){throw 'Verify must never provision a missing faculty account.'}
Write-Output 'PASS absent staff account leaves the separate faculty check unverified'
$bootstrap['accounts']['staff:11']=@{accountId='current'}
if($null -ne (Get-DrlM2RegularFacultyKey $scopes $regular '11')){throw 'The advisor cannot be used as a denied faculty reader.'}
Write-Output 'PASS exclude an advisor who also represents the faculty'
if((Get-DrlM2RegularFacultyKey $scopes $regular '12') -cne 'regularFaculty'){throw 'Use the representative of the regular class faculty.'}
Write-Output 'PASS identify the regular class faculty reader from the existing accounts'
$personas.Add(@{key='advisor1';profileId='11';username='200011'})
if((Get-DrlM2RegularFacultyKey $scopes $regular '12') -cne 'advisor1'){throw 'Reuse an authenticated staff identity assigned to another class.'}
Write-Output 'PASS reuse an existing persona representing the regular class faculty'
Write-Output 'Tests run: 17, pass: 17, fail: 0, error: 0, skip: 0. SQL/API/filesystem writes: none.'
