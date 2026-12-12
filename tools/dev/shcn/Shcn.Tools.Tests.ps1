#requires -Version 7.0
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'Seed.Package.ps1')
. (Join-Path $PSScriptRoot 'Phase1.Package.ps1')
. (Join-Path $PSScriptRoot 'Phase2.Package.ps1')
$taskPassed=0
function Check([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message};$script:taskPassed++}
function Must-Reject([scriptblock]$Action,[string]$Message){$rejected=$false;try{[void](&$Action)}catch{$rejected=$true};Check $rejected $Message}
$package=Read-ShcnSeedPackage $PSScriptRoot
Check ($package.Manifest.version -ceq '1.6.0') 'Expected Phase 2 seed package version'
Check ($package.Manifest.requiredCtsvMigration -ceq '84') 'Phase 2 requires V84 unified target schema'
$policy=New-ShcnDevSettings $package
Check ($policy['ctsv.shcn.phan-cong-khoa.staff-code-column'] -ceq 'MA_CB') 'Pinned MaHS mapping'
Check (-not $policy.ContainsKey('ctsv.shcn.phan-cong-khoa.prepare-role-codes')) 'Configuration cannot grant prepare'
Check ($policy['ctsv.shcn.signing.mode'] -ceq 'TEST' -and $policy['ctsv.shcn.signing.enabled'] -eq $false) 'Signing sample stays disabled in real CA TEST mode'
$specs=@(Get-ShcnPhase1AccountSpecs)
Check ($specs.Count -eq 5) 'Five distinct Phase 1 DEV accounts required'
Check (@($specs.Name|Select-Object -Unique).Count -eq 5) 'Account names must be unique'
Check (@($specs|Where-Object Scope -ceq 'GLOBAL').Count -eq 3) 'Three school-wide roles must have global scopes'
Check (($specs|Where-Object Name -ceq 'dev.phophong').Role -ceq 'shcn_pho_phong') 'Deputy role must not use a V60 canonical role'
Check (($specs|Where-Object Name -ceq 'dev.bgh').Role -ceq 'shcn_pho_hieu_truong') 'BGH role must not use a V60 canonical role'
$phase2=@(Get-ShcnPhase2AccountSpecs)
Check (($specs.Count+$phase2.Count) -eq 8) 'Eight SHCN identities supported across both phases'
Check (@(($specs.Name+$phase2.Name)|Select-Object -Unique).Count -eq 8) 'No account name collision'
Check (@($phase2|Where-Object Name -ceq 'dev.sinhvien').Count -eq 0) 'Preserve shared DEV student; owner chose SHCN alias'
Check (($phase2|Where-Object Name -ceq 'dev.shcn.sinhvien').Role -eq $null) 'Student recognition needs no business role'
Check (($phase2|Where-Object Name -ceq 'dev.loptruong').Role -ceq 'shcn_lop_truong') 'Namespace class-president role'
Check (($phase2|Where-Object Name -ceq 'dev.thukykhoa').Scope -ceq 'FACULTY') 'Secretary scope is faculty-bound'
Check ($policy['ctsv.shcn.signing.test-first-signer-email'] -ceq 'officer.e@dut.udn.vn') 'Official first test certificate email'
Check ($policy['ctsv.shcn.signing.test-second-signer-email'] -ceq 'staff.c@dut.udn.vn') 'Official second test certificate email'
$spec=$phase2|Where-Object Name -ceq 'dev.loptruong'
$profile=@{Id=11L;Source=1L;SourceId='owned-student';ScopeId=$null}
$phase2Record=@{Name=$spec.Name;Role=$spec.Role;Profile=$spec.Profile;ProfileId=11L;Source=1L;SourceId='owned-student';ScopeId=$null}
Assert-ShcnPhase2AccountRecord $spec $phase2Record $profile
Check $true 'Matching Phase 2 durable intent accepted'
foreach($changed in @('Name','Role','Profile','SourceId','ScopeId')){
 $badRecord=$phase2Record.Clone();$badRecord[$changed]='changed'
 Must-Reject {Assert-ShcnPhase2AccountRecord $spec $badRecord $profile} "Changed Phase 2 $changed cannot be adopted"
}
$globalSpec=@($specs|Where-Object Name -ceq 'dev.bgh')[0]
$intent=@{Name=$globalSpec.Name;Role=$globalSpec.Role;Staff=$globalSpec.Staff;Scope='GLOBAL';SourceId=10L;AuthAttempts=@{}}
Assert-ShcnPhase1AccountRecord $globalSpec $intent 10L
Check $true 'Matching durable account intent accepted'
Must-Reject {Assert-ShcnPhase1AccountRecord $globalSpec $intent 11L} 'Changed source profile must not be adopted'
Must-Reject {Assert-ShcnPhase1AccountRecord $globalSpec $intent 0L} 'Source profile ID must be positive'
$other=$intent.Clone();$other.Scope='FACULTY'
Must-Reject {Assert-ShcnPhase1AccountRecord $globalSpec $other 10L} 'Global account cannot acquire a faculty scope'
Assert-ShcnPhase1GrantAttempt $intent $globalSpec.Role $false
Check $true 'First explicit Auth grant can proceed'
$intent.AuthAttempts[$globalSpec.Role]=$true
Must-Reject {Assert-ShcnPhase1GrantAttempt $intent $globalSpec.Role $false} 'Revoked or unknown Auth outcome must never be regranted automatically'
Assert-ShcnPhase1GrantAttempt $intent $globalSpec.Role $true
Check $true 'Existing owned Auth grant supports an idempotent repeat'
Check (Assert-ShcnSeedRecord $package $null $true) 'Fresh seed may initialize its version record'
Must-Reject {Assert-ShcnSeedRecord $package $null} 'Accounts/start must reject missing DB package version'
$record=@{PackageId=$package.Manifest.packageId;Version=$package.Manifest.version;ManifestSHA256=$package.ManifestSHA256;SourceCode=$package.Manifest.sourceCode}
Check (Assert-ShcnSeedRecord $package $record) 'Matching DB package version/checksum accepted'
foreach($field in @('Version','ManifestSHA256','SourceCode')){
 $badRecord=$record.Clone();$badRecord[$field]='wrong'
 Must-Reject {Assert-ShcnSeedRecord $package $badRecord} "DB package mismatch must stop: $field"
}
$legacy=@{PackageId=$package.Manifest.packageId;Version='1.0.0';ManifestSHA256='3F86E56BDCE0F0A398C5E5A3A4FFE7F6B5208F707DC9C3A1488B63F38A584649';SourceCode=$package.Manifest.sourceCode}
Check (Assert-ShcnUpgradeRecord $package $legacy) 'Reviewed legacy v1.0.0 accepted by explicit upgrade'
$prior=@{PackageId=$package.Manifest.packageId;Version='1.1.0';ManifestSHA256='58B0CE0E8584A73E35123A7FAC40D2BDEB0D923F71CA59B48EB0B50AF528F623';SourceCode=$package.Manifest.sourceCode}
Check (Assert-ShcnUpgradeRecord $package $prior) 'Reviewed v1.1.0 accepted only by explicit upgrade'
$previousPhase1=@{PackageId=$package.Manifest.packageId;Version='1.2.0';ManifestSHA256='765274A6BA115D70DA3192B4383EE4402974FFEDDD51D8F7DBE5E616F88285BB';SourceCode=$package.Manifest.sourceCode}
Check (Assert-ShcnUpgradeRecord $package $previousPhase1) 'Reviewed v1.2.0 accepted only by explicit upgrade'
Must-Reject {Assert-ShcnSeedRecord $package $previousPhase1} 'Ordinary commands cannot silently adopt v1.2.0'
$previousFacultyV2=@{PackageId=$package.Manifest.packageId;Version='1.3.0';ManifestSHA256='8B2C79E30A540567BC0906D3A98F29171DD879E6DA27196C18F1432874F2BB50';SourceCode=$package.Manifest.sourceCode}
Check (Assert-ShcnUpgradeRecord $package $previousFacultyV2) 'Reviewed v1.3.0 accepted only by explicit upgrade'
Must-Reject {Assert-ShcnSeedRecord $package $previousFacultyV2} 'Ordinary commands cannot silently adopt v1.3.0'
Must-Reject {Assert-ShcnSeedRecord $package $prior} 'Normal commands cannot silently adopt an older package'
Must-Reject {Assert-ShcnSeedRecord $package $legacy} 'Normal seed/start cannot silently upgrade'
$wrongLegacy=$legacy.Clone();$wrongLegacy.ManifestSHA256='wrong'
Must-Reject {Assert-ShcnUpgradeRecord $package $wrongLegacy} 'Unknown legacy checksum cannot upgrade'
$previousPhase2=@{PackageId=$package.Manifest.packageId;Version='1.5.0';ManifestSHA256='C82EA123D16CB998A67299E9D0BC33F6000545F882E8CED0EF2B8E979ED33BBC';SourceCode=$package.Manifest.sourceCode}
Check (Assert-ShcnUpgradeRecord $package $previousPhase2) 'Reviewed v1.5.0 accepted only by explicit upgrade'
Must-Reject {Assert-ShcnSeedRecord $package $previousPhase2} 'Ordinary commands cannot silently adopt v1.5.0'
Check (Assert-ShcnUpgradeRecord $package $record) 'Already upgraded database supports resume/no-op'
foreach($name in @('dev-shcn.ps1','Seed.Package.ps1','Phase1.Package.ps1','Phase2.Package.ps1','Import-ShcnLopHocPhan.ps1','Import-ShcnLopHocPhan.Tests.ps1','Shcn.Tools.Tests.ps1')){
 $errors=$null;[Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $name),[ref]$null,[ref]$errors)|Out-Null
 Check ($errors.Count -eq 0) "PowerShell syntax: $name"
}
$scriptText=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'dev-shcn.ps1') -Raw
Check ($scriptText.Contains("V84__sync_04_unify_26_target_schema.sql")) 'dev-shcn.ps1 must enforce V84 preflight guard matching requiredCtsvMigration 84'
foreach($name in @('dev-shcn.ps1','Phase1.Package.ps1','Phase2.Package.ps1')){
 $seedText=Get-Content -LiteralPath (Join-Path $PSScriptRoot $name) -Raw
 Check (-not $seedText.Contains('la_giang_vien')) "SHCN seed must not depend on the retired lecturer flag: $name"
 Check (-not $seedText.Contains('can_bo_ben_ngoai_id')) "SHCN seed must not depend on dropped can_bo_ben_ngoai_id: $name"
}
Check (-not $scriptText.Contains('G:\26-27')) 'No author machine drive/path'
Check (-not $scriptText.Contains('Miu Miu')) 'No author username'
& (Join-Path $PSHOME 'pwsh.exe') -NoProfile -File (Join-Path $PSScriptRoot 'dev-shcn.ps1') check-package -ProjectRoot (Join-Path ([IO.Path]::GetTempPath()) 'shcn-no-dev-project-needed')
Check ($LASTEXITCODE -eq 0) 'Package validation must not need a project, database, registry or credentials'
$temp=Join-Path ([IO.Path]::GetTempPath()) ('shcn-package-tests-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $temp|Out-Null
$names=@($package.Manifest.files.Keys)+@('seed-manifest.json')
try{
 foreach($name in $names){Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $temp $name)}
 $manifest=Join-Path $temp 'seed-manifest.json'
 $script=Join-Path $temp 'dev-shcn.ps1'
 [IO.File]::AppendAllText($script,"`n# modified file`n")
 Must-Reject {Read-ShcnSeedPackage $temp} 'Changed seed content must fail checksum'
 Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'dev-shcn.ps1') -Destination $script -Force
 $lf=[IO.File]::ReadAllText($script).Replace("`r`n","`n");[IO.File]::WriteAllText($script,$lf.Replace("`n","`r`n"))
 Check ((Read-ShcnSeedPackage $temp).ManifestSHA256 -ceq $package.ManifestSHA256) 'Git LF/CRLF conversion must not change the package identity'
 $bad=Get-Content -LiteralPath $manifest -Raw|ConvertFrom-Json -AsHashtable;$bad.files.Remove('dev-shcn.ps1');$bad.files['../outside.ps1']='0'*64
 $bad|ConvertTo-Json -Depth 8|Set-Content -LiteralPath $manifest -Encoding utf8
 Must-Reject {Read-ShcnSeedPackage $temp} 'Manifest path traversal must fail'
 Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'seed-manifest.json') -Destination $manifest -Force
 $bad=Get-Content -LiteralPath $manifest -Raw|ConvertFrom-Json -AsHashtable;$bad.version='not-a-version';$bad|ConvertTo-Json -Depth 8|Set-Content -LiteralPath $manifest -Encoding utf8
 Must-Reject {Read-ShcnSeedPackage $temp} 'Malformed seed version must fail'
}finally{
 # Only known files in the exact temporary directory are removed; no recursive deletion.
 foreach($name in $names){$file=Join-Path $temp $name;if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file}}
 Remove-Item -LiteralPath $temp
}
Write-Output "SHCN seed package checks passed: $taskPassed; no SQL/Auth calls."
& (Join-Path $PSHOME 'pwsh.exe') -NoProfile -File (Join-Path $PSScriptRoot 'Import-ShcnLopHocPhan.Tests.ps1')
if($LASTEXITCODE -ne 0){throw 'SHCN synthetic CSV import checks failed'}
