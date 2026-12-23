#requires -Version 7.0
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$path = Join-Path $PSScriptRoot 'Drl.Bootstrap.ps1'
$source = Get-Content -LiteralPath $path -Raw
$tokens = $parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseInput($source, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count -gt 0) { throw 'Bootstrap must parse before the behavior tests can run.' }
$definitions = @{}
foreach ($definition in $ast.EndBlock.Statements | Where-Object {
    $_ -is [System.Management.Automation.Language.FunctionDefinitionAst]
}) {
    $definitions[$definition.Name] = $definition.Extent.Text
}
foreach ($name in @('Provision', 'Ensure-Round')) {
    if (-not $definitions.ContainsKey($name)) { throw "Bootstrap function $name is missing." }
    . ([scriptblock]::Create($definitions[$name]))
}

function Save-Ledger { $script:saves++ }
function Protect-DevSecret([string]$Value) { return "protected:$Value" }
function Open-DevSecret([string]$Value) { return $Value.Substring(10) }
function Key([string]$Name) { return "key:$Name" }
function Write-Pass([string]$Message) { Write-Output "PASS $Message" }

$script:saves = 0
$script:requests = @()
$script:profileRows = @(@{tab = 'staff'; profileId = '501'; code = '11088'; accountId = 'account-1'})
$script:roundRows = @(@{roundCode = 'DRL-2520-M2'; roundId = 'round-1'})
$users = '/users'
$rounds = '/rounds'
$admin = @{}
$ledger = @{accounts = @{}; rounds = @{}; keys = @{}}

function Read-All($Who, [string]$Path) {
    if ($Path -like "$users*keyword=*") { return ,$script:profileRows }
    return ,@(@{semesterCode = '2520'; semesterId = 'semester-1'})
}

function Http($Who, [string]$Path, [string]$Method = 'GET', $Body = $null,
    [string]$Idempotency = '', [string]$Tag = '') {
    $script:requests += ,@{path = $Path; method = $Method}
    if ($Path -eq "$users/tai-khoan/account-1" -and $Method -eq 'GET') {
        return @{Body = @{status = 'ACTIVE'; username = '11088'; profiles = @(@{profileType = 'staff'; profileId = '501'; code = '11088'; authVerified = $true; identityLinked = $true})}; Tag = 'etag-1'}
    }
    if ($Path -eq "$users/tai-khoan/account-1/mat-khau" -and $Method -eq 'PUT') {
        if ($Body.newPassword -cne '11088' -or $Tag -cne 'etag-1') { throw 'Password reconciliation was not conditional.' }
        return @{Body = $null; Tag = ''; Status = 204}
    }
    if ($Path -like "$rounds`?semesterId=*") {
        return @{Body = @{items = $script:roundRows}; Tag = ''; Status = 200}
    }
    if ($Path -eq "$rounds/round-1/danh-sach-xet/tong-hop") {
        return @{Body = @{groups = @(@{evaluationClassId = 1})}; Tag = ''; Status = 200}
    }
    if ($Path -eq "$rounds/round-1/phan-cong") {
        return @{Body = @{status = 'OPEN'; allowedActions = @()}; Tag = 'open-tag'; Status = 200}
    }
    if ($Path -eq "$rounds/round-1") {
        return @{Body = @{status = 'OPEN'; roundId = 'round-1'}; Tag = ''; Status = 200}
    }
    throw "Unexpected stub request $Method $Path"
}

$account = Provision 'staff' '501' '11088'
if ($account['accountId'] -cne 'account-1') { throw 'Existing account was not reused.' }
if (@($script:requests | Where-Object method -CEQ 'POST').Count -ne 0) { throw 'Existing account caused a duplicate create.' }
if (@($script:requests | Where-Object method -CEQ 'PUT').Count -ne 1) { throw 'Existing account password was not reconciled once.' }
Write-Pass 'reuse linked account and reset password with ETag'

$script:requests = @()
$ledger = @{accounts = @{}; rounds = @{}; keys = @{}}
$round = Ensure-Round @{} '2520' 'DRL-2520-M2' 'form-1' $false
if ($round['roundId'] -cne 'round-1' -or $round['status'] -cne 'OPEN') { throw 'Existing round was not reused.' }
if (@($script:requests | Where-Object method -CEQ 'POST').Count -ne 0) { throw 'Existing round caused a duplicate write.' }
if (-not $ledger['rounds']['DRL-2520-M2']['reusedExisting']) { throw 'Round reuse was not recorded.' }
Write-Pass 'reuse existing round without duplicate create or open'

Write-Pass 'Bootstrap parser and idempotency branches are present'
