#requires -Version 7
param([ValidateSet('clone','dev')][string]$Target='clone',[switch]$MutateAuthorization,[switch]$IncludeFiles)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'));Set-Location -LiteralPath $root
. ./tools/dev/Dev.Common.ps1
if($MutateAuthorization -and $Target -ne 'clone'){throw 'Authorization mutation tests are clone-only'}
$homeDev=Get-DevHome $root;$config=Read-DevConfig $homeDev
$base=if($Target -eq 'clone'){'https://127.0.0.1:8445'}else{'https://127.0.0.1:8443'}
$database=if($Target -eq 'clone'){'ctsv_authz_upgrade_test_20261214'}else{'ctsv_dev'}
$origin='https://127.0.0.1:5173';$prefix='/api/ctsv/mghp';$adminRoot='/api/ctsv/nen-tang/quan-tri/phan-quyen'
$out=Join-Path $root "docs/mghp/main-authz-sync-20261214/http-$Target.json"
if(Test-Path -LiteralPath $out){Copy-Item -LiteralPath $out -Destination ($out.Replace('.json','-attempt-'+(Get-Date -Format 'HHmmssfff')+'.json'))}
$proof=[Collections.Generic.List[object]]::new();$sessions=@{}
function Save-Proof([string]$status){@{target=$Target;database=$database;backend=$base;status=$status;cases=$proof;at=(Get-Date -Format o);services='REAL HTTPS/Spring/SQL; no CA signing';authorizationMutation=[bool]$MutateAuthorization}|ConvertTo-Json -Depth 8|Set-Content -LiteralPath $out -Encoding utf8}
function Assert([bool]$condition,[string]$message){if(!$condition){throw $message}}
function Login([string]$label,[string]$username,[string]$password){
 $s=[Microsoft.PowerShell.Commands.WebRequestSession]::new()
 $r=Invoke-WebRequest -Uri "$base/api/xac-thuc/dang-nhap" -Method Post -WebSession $s -Headers @{Origin=$origin;'X-CSRF-Protection'='1'} -ContentType application/json -Body (@{username=$username;password=$password}|ConvertTo-Json -Compress) -SkipHttpErrorCheck -TimeoutSec 25
 if($r.StatusCode -ne 200){throw "Login $label failed with status $($r.StatusCode)"}
 $value=ConvertFrom-DevResponse $r.Content
 $sessions[$label]=@{session=$s;token=$value.accessToken}
}
function Call([string]$actor,[string]$method,[string]$path,[int]$expected=200,$body=$null,[hashtable]$extra=@{}){
 $headers=@{Accept='application/json'};if($actor){$headers.Authorization='Bearer '+$sessions[$actor].token};foreach($key in $extra.Keys){$headers[$key]=$extra[$key]}
 $options=@{Uri=$base+$path;Method=$method;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($actor){$options.WebSession=$sessions[$actor].session;$options.WebSession.Headers.Clear()}
 if($null -ne $body){$options.ContentType='application/json';$options.Body=$body|ConvertTo-Json -Depth 16 -Compress}
 $r=Invoke-WebRequest @options
 $value=$null;if([string]$r.Headers['Content-Type'] -match 'json' -and $r.Content){$value=ConvertFrom-DevResponse $r.Content}
 $errorCode=if($r.StatusCode -lt 400){$null}elseif($null -ne $value -and $null -ne $value.PSObject.Properties['errorCode']){$value.errorCode}elseif($null -ne $value -and $null -ne $value.PSObject.Properties['code']){$value.code}else{$null}
 $action=if($null -ne $value -and $null -ne $value.PSObject.Properties['authzAction']){$value.authzAction}else{$null}
 $proof.Add(@{actor=$actor;method=$method;path=$path;status=[int]$r.StatusCode;errorCode=$errorCode;authzAction=$action});Save-Proof 'RUNNING'
 if($r.StatusCode -ne $expected){throw "$method $path actual=$($r.StatusCode), expected=$expected, code=$errorCode"}
 return @{data=$value;tag=[string]$r.Headers['ETag'];response=$r}
}
try{
 foreach($role in @('admin','specialist','student')){Login $role $config.Accounts.$role.Username (Open-DevSecret $config.Accounts.$role.Password)}
 $p11=Get-Content -LiteralPath (Join-Path $homeDev 'p11-accounts.dpapi.json') -Raw|ConvertFrom-Json
 foreach($role in @('PP','PHT')){Login $role $p11.$role.Username (Open-DevSecret $p11.$role.Password)}
 $students=(Get-Content 'docs/mghp/full-round-20261202/students.json' -Raw|ConvertFrom-Json).students
 foreach($n in @(1,2)){$s=$students|Where-Object n -EQ $n;Login "sv$n" $s.username (Open-DevSecret $config.Accounts.student.Password)}
 $caps=@{};foreach($actor in @('admin','specialist','student','PP','PHT','sv1','sv2')){$caps[$actor]=(Call $actor GET '/api/ctsv/nen-tang/toi/quyen-han').data}
 Assert ($caps.admin.platformPermissions -contains 'ctsv.signing.support') 'Admin support permission missing'
 Assert ($null -eq $caps.admin.managementPermissions.PSObject.Properties['MGHP'] -or @($caps.admin.managementPermissions.MGHP).Count -eq 0) 'Admin received implicit MGHP business permissions'
 Assert ($caps.specialist.managementPermissions.MGHP -contains 'mghp.record.review') 'CV management permission missing'
 Assert ($caps.PP.managementPermissions.MGHP -notcontains 'mghp.record.read') 'PP has raw dossier permission'
 Assert ($caps.PHT.managementPermissions.MGHP -notcontains 'mghp.record.read') 'PHT has raw dossier permission'
 Assert ($null -eq $caps.sv1.PSObject.Properties['degradedModules'] -or @($caps.sv1.degradedModules).Count -eq 0) 'Dynamic module bootstrap degraded'
 Assert ($null -ne $caps.sv1.contextualAreas.PSObject.Properties['MGHP']) 'MGHP student area missing'
 $null=Call '' GET "$prefix/quan-ly/ho-so" 401
 $null=Call '' GET "$prefix/quan-ly/ho-so" 401 $null @{Authorization='Bearer invalid.invalid.invalid'}
 foreach($actor in @('admin','student','PP','PHT')){$null=Call $actor GET "$prefix/quan-ly/ho-so/30051" 403}
 $list=Call specialist GET "$prefix/quan-ly/ho-so?size=100";Assert ($list.data.totalElements -eq 25) 'Expected preserved 25 dossiers'
 $list=Call specialist GET "$prefix/quan-ly/ho-so?roundId=50057&size=100";Assert ($list.data.totalElements -eq 15) 'Expected preserved full-round 15 dossiers'
 $null=Call specialist GET "$prefix/quan-ly/dot-xet?size=100"
 $null=Call specialist GET "$prefix/quan-ly/chinh-sach"
 $null=Call specialist GET "$prefix/quan-ly/minh-chung/nghia-vu"
 $null=Call specialist GET "$prefix/quan-ly/truy-linh/dot-xet"
 $null=Call specialist GET "$prefix/quan-ly/bao-cao/danh-sach-ho-so/tuy-chon"
 $null=Call specialist GET "$prefix/quan-ly/bo-loc-dot-xet?scope=reports"
 $null=Call specialist GET '/api/ctsv/nen-tang/danh-muc?kind=semesters&size=100'
 $dossiers=@{}
 foreach($actor in @('sv1','sv2')){
  $own=Call $actor GET "$prefix/ca-nhan/ho-so?size=100";Assert ($own.data.totalElements -eq 1) "Owned collection incorrect: $actor"
  $id=$own.data.items[0].id;$dossiers[$actor]=(Call $actor GET "$prefix/ca-nhan/ho-so/$id").data
  $null=Call $actor GET "$prefix/ca-nhan/cong-sinh-vien/thong-tin"
  $null=Call $actor GET "$prefix/ca-nhan/cong-sinh-vien/ket-qua-mghp"
 }
 $wrong=Call sv1 GET "$prefix/ca-nhan/ho-so/30052" 404;Assert ($wrong.data.errorCode -eq 'RESOURCE_NOT_FOUND') 'Wrong-owner 404 code'
 $missing=Call sv1 GET "$prefix/ca-nhan/ho-so/9223372036854775807" 404;Assert ($missing.data.errorCode -eq $wrong.data.errorCode) 'Object-existence side channel'
 $null=Call sv1 GET "$prefix/ca-nhan/ho-so/30051/phien-ban/30068" 404
 $null=Call PP GET "$prefix/ca-nhan/ho-so/30051" 403
 $null=Call sv1 GET "$prefix/quan-ly;probe/ho-so/30051" 403
 $null=Call sv1 GET "$prefix/ca-nhan/ho-so/30051" 400 $null @{'X-Active-Role'='cv_ctsv'}
 $null=Call specialist GET "$prefix/ho-so/30051" 404
 $null=Call specialist GET '/api/ctsv/yeu-cau-ky/1' 404
 $null=Call sv1 GET '/api/cong-sinh-vien/toi/ket-qua-mghp' 404
 foreach($actor in @('specialist','PP','PHT')){$null=Call $actor GET "$prefix/quan-ly/tai-lieu-ky?size=100"}
 $null=Call admin GET '/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co'
 $null=Call admin GET '/api/ctsv/nen-tang/quan-tri/ky-so/mghp/chung-thu'
 $null=Call specialist GET '/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co' 403
 $null=Call PP GET "$prefix/quan-ly/bo-loc-dot-xet?scope=rounds" 403
 $null=Call PP GET "$prefix/quan-ly/bo-loc-dot-xet?scope=reports"
 $null=Call PP GET "$prefix/quan-ly/bao-cao/danh-sach-ho-so/tuy-chon" 403
 if($IncludeFiles){
  $ownFile=$dossiers.sv1.submittedVersions[0].documents[0].fileId
  $otherFile=$dossiers.sv2.submittedVersions[0].documents[0].fileId
  Assert ($ownFile -ne $otherFile) 'IDOR dataset requires different physical file records'
  $null=Call sv1 GET "$prefix/ca-nhan/tep/$otherFile/noi-dung" 404
  $null=Call admin GET "$prefix/quan-ly/tep/$ownFile/noi-dung" 403
  $null=Call PP GET "$prefix/quan-ly/tep/$ownFile/noi-dung" 404
  $null=Call PHT GET "$prefix/quan-ly/tep/$ownFile/noi-dung" 404
  $pdf=Call sv1 GET "$prefix/ca-nhan/tep/$ownFile/noi-dung"
  $bytes=$pdf.response.RawContentStream.ToArray();Assert ($bytes.Length -gt 5 -and [Text.Encoding]::ASCII.GetString($bytes,0,5) -eq '%PDF-') 'Own PDF bytes invalid'
  foreach($type in @('BB','QD')){
   $saved=Get-Content "docs/mghp/full-round-20261202/signing-$type.json" -Raw|ConvertFrom-Json
   $signed=(Call specialist GET "$prefix/quan-ly/yeu-cau-ky/$($saved.id)").data
   Assert ($signed.status -eq 'completed') 'Historical signed request changed'
   foreach($step in $signed.steps){
    $f=$step.outputFile;$download=Call specialist GET "$prefix/quan-ly/tep/$($f.id)/noi-dung"
    $hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($download.response.RawContentStream.ToArray())).ToLowerInvariant()
    $expected=($saved.steps|Where-Object id -EQ $step.id).outputFile
    Assert ($hash -eq $expected.sha256 -and $f.id -eq $expected.id) 'Historical signed PDF ID/hash changed'
   }
  }
 }
 if($MutateAuthorization){
  $grants=(Call admin GET "$adminRoot/cap-quyen?userId=3&moduleCode=MGHP").data.items
  $grant=$grants|Where-Object roleCode -EQ 'cv_ctsv'|Select-Object -First 1;Assert ($null -ne $grant) 'CV canonical grant missing'
  $detail=Call admin GET "$adminRoot/cap-quyen/$($grant.grantId)"
  Assert ($detail.data.effectiveBreakdown.deniedPermissions.Count -eq 0) 'Fixture has an unexpected existing DENY; do not overwrite'
  try{
   $null=Call admin PUT "$adminRoot/cap-quyen/$($grant.grantId)/ngoai-le-chan" 200 @{deniedPermissionCodes=@('mghp.record.read');reason='AUTHZ-20261214 clone test: revoke access on next request'} @{'If-Match'=$detail.tag}
   $null=Call specialist GET "$prefix/quan-ly/ho-so/30051" 403
   $null=Call specialist GET "$prefix/quan-ly/ho-so/9223372036854775807" 403
  }finally{
   $current=Call admin GET "$adminRoot/cap-quyen/$($grant.grantId)"
   $null=Call admin PUT "$adminRoot/cap-quyen/$($grant.grantId)/ngoai-le-chan" 200 @{deniedPermissionCodes=@();reason='AUTHZ-20261214 clone test: restore original permission'} @{'If-Match'=$current.tag}
  }
  $null=Call specialist GET "$prefix/quan-ly/ho-so/30051"
  # All changes below are on the guarded task clone and restored via the real Admin API.
  $codes=(Call admin GET "$adminRoot/quyen?moduleCode=MGHP").data
  $permission=$codes|Where-Object permissionCode -EQ 'mghp.self.read'
  Assert ($permission.active -eq $true) 'Personal read fixture must start active'
  try{
   $null=Call admin PATCH "$adminRoot/quyen/mghp.self.read/trang-thai" 200 @{active=$false;reason='AUTHZ-20261214 clone: personal permission kill switch'} @{'If-Match'=$permission.etag}
   $null=Call sv1 GET "$prefix/ca-nhan/ho-so/30051" 403
  }finally{
   $permission=(Call admin GET "$adminRoot/quyen?moduleCode=MGHP").data|Where-Object permissionCode -EQ 'mghp.self.read'
   $null=Call admin PATCH "$adminRoot/quyen/mghp.self.read/trang-thai" 200 @{active=$true;reason='AUTHZ-20261214 clone: restore personal read'} @{'If-Match'=$permission.etag}
  }
  $null=Call sv1 GET "$prefix/ca-nhan/ho-so/30051"
  $role=(Call admin GET "$adminRoot/vai-tro").data|Where-Object roleCode -EQ 'cv_ctsv'
  Assert ($role.active -eq $true) 'CV role fixture must start active'
  try{
   $null=Call admin PATCH "$adminRoot/vai-tro/cv_ctsv/trang-thai" 200 @{active=$false;reason='AUTHZ-20261214 clone: inactive role'} @{'If-Match'=$role.etag}
   $null=Call specialist GET "$prefix/quan-ly/ho-so/30051" 403
  }finally{
   $role=(Call admin GET "$adminRoot/vai-tro").data|Where-Object roleCode -EQ 'cv_ctsv'
   $null=Call admin PATCH "$adminRoot/vai-tro/cv_ctsv/trang-thai" 200 @{active=$true;reason='AUTHZ-20261214 clone: restore role'} @{'If-Match'=$role.etag}
  }
  $null=Call specialist GET "$prefix/quan-ly/ho-so/30051"
  $identity=Call admin GET "$adminRoot/nguoi-dung/3"
  Assert ($identity.data.active -eq $true) 'CV identity fixture must start active'
  try{
   $null=Call admin PATCH "$adminRoot/nguoi-dung/3" 200 @{active=$false;reason='AUTHZ-20261214 clone: disabled L1 identity'} @{'If-Match'=$identity.tag}
   $null=Call specialist GET "$prefix/quan-ly/ho-so/30051" 403
  }finally{
   $identity=Call admin GET "$adminRoot/nguoi-dung/3"
   $null=Call admin PATCH "$adminRoot/nguoi-dung/3" 200 @{active=$true;reason='AUTHZ-20261214 clone: restore identity'} @{'If-Match'=$identity.tag}
  }
  $null=Call specialist GET "$prefix/quan-ly/ho-so/30051"
  $identity=Call admin GET "$adminRoot/nguoi-dung/3"
  $null=Call admin PATCH "$adminRoot/nguoi-dung/3" 428 @{active=$true;reason='AUTHZ-20261214 missing CAS is rejected'}
  try{
   $changed=Call admin PATCH "$adminRoot/nguoi-dung/3" 200 @{active=$false;reason='AUTHZ-20261214 clone: CAS fence with a real change'} @{'If-Match'=$identity.tag}
   $null=Call admin PATCH "$adminRoot/nguoi-dung/3" 412 @{active=$true;reason='AUTHZ-20261214 clone: stale CAS cannot overwrite'} @{'If-Match'=$identity.tag}
  }finally{
   $current=Call admin GET "$adminRoot/nguoi-dung/3"
   $null=Call admin PATCH "$adminRoot/nguoi-dung/3" 200 @{active=$true;reason='AUTHZ-20261214 clone: restore identity after CAS'} @{'If-Match'=$current.tag}
  }
  $null=Call specialist GET "$prefix/quan-ly/ho-so/30051"
  foreach($actor in @('admin','PP','PHT','sv1')){
   $null=Call $actor POST "$prefix/quan-ly/ho-so/30051/ket-luan" 403 @{result='approved'}
   $null=Call $actor PUT "$prefix/quan-ly/ho-so/30051/dieu-kien-online" 403 @{}
  }
  # Invalid payload is checked before the business CAS in this command. Missing/stale CAS is
  # proved above on a writable identity; a historically sealed dossier is not a writable fixture.
  $null=Call specialist PUT "$prefix/quan-ly/ho-so/30051/dieu-kien-online" 400 @{untrustedOwner='12'}
  $null=Call sv1 GET "$prefix/ca-nhan/ho-so?studentId=12" 400
 }
 Save-Proof 'PASS';Write-Output "PASS HTTP $Target $($proof.Count) calls; seven sessions, no CA signing, no MGHP business writes."
}catch{Save-Proof 'FAIL';throw}finally{foreach($s in $sessions.Values){$s.token=$null}}
