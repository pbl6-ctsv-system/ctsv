#requires -Version 7.0
# v1.0.0: guarded DEV reads and existing public Auth/Foundation API calls.
# No credentials or tokens are written to evidence. No SQL mutation is supported.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$shcnRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $shcnRoot 'tools/dev/Dev.Common.ps1')
$shcnHome=Get-DevHome $shcnRoot
$shcnConfig=Read-DevConfig $shcnHome
if([IO.Path]::GetFullPath($shcnConfig.Root) -cne $shcnRoot -or $shcnConfig.BackendPort -ne 8443 -or $shcnConfig.FrontendPort -ne 5173){throw 'Exact DEV checkout and loopback ports required.'}
$shcnBase='https://127.0.0.1:8443'
$shcnOrigin='https://127.0.0.1:5173'
$shcnOut=Join-Path $shcnRoot 'target/shcn-authz-rollout-20261223'
[void][IO.Directory]::CreateDirectory($shcnOut)
$script:shcnTokens=@{}
$script:shcnHttpEvents=[Collections.Generic.List[object]]::new()
$shcnSqlPort=Get-Dev2022Port
$shcnDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$shcnSqlPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;ApplicationIntent=ReadOnly;Application Name=SHCN Authz DEV v1")

function Read-ShcnRows([string]$Sql,[object[]]$Values=@()){
 if($Sql -notmatch '^\s*(SELECT|WITH)\b' -or $Sql -match '\b(INSERT|UPDATE|DELETE|MERGE|DROP|ALTER|CREATE|TRUNCATE|EXEC|EXECUTE|BACKUP|RESTORE|GRANT|DENY|REVOKE|INTO)\b'){throw 'Only SELECT/CTE SQL is supported by this tool.'}
 $q=$shcnDb.CreateCommand();$q.CommandTimeout=30;$q.CommandText='SET NOCOUNT ON; SET LOCK_TIMEOUT 5000; '+$Sql
 for($i=0;$i -lt $Values.Count;$i++){[void]$q.Parameters.AddWithValue("@p$i",$(if($null -eq $Values[$i]){[DBNull]::Value}else{$Values[$i]}))}
 try{
  $reader=$q.ExecuteReader()
  try{while($reader.Read()){
   $row=[ordered]@{}
   for($i=0;$i -lt $reader.FieldCount;$i++){
    $v=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}
    if($v -is [DateTime] -or $v -is [DateTimeOffset]){$v=$v.ToString('o')}
    if($v -is [byte[]]){$v=[Convert]::ToHexString($v)}
    $row[$reader.GetName($i)]=$v
   }
   [pscustomobject]$row
  }}finally{$reader.Dispose()}
 }finally{$q.Dispose()}
}
function Save-ShcnEvidence([string]$Name,$Value){
 if($Name -notmatch '^[a-z0-9_-]+$'){throw 'Invalid evidence name.'}
 $data=[ordered]@{package='ctsv.shcn.authz.dev';version='1.0.0';recordedAtUtc=[DateTime]::UtcNow.ToString('o');database='DEV2022/ctsv_dev';data=$Value}
 [IO.File]::WriteAllText((Join-Path $shcnOut ($Name+'.json')),($data|ConvertTo-Json -Depth 30),[Text.UTF8Encoding]::new($false))
}
function Open-ShcnTarget {
 $shcnDb.Open()
 $target=@(Read-ShcnRows @'
SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name
FROM sys.databases WHERE database_id=DB_ID()
'@)
 if($target.Count -ne 1 -or $target[0].dbname -cne 'ctsv_dev' -or $target[0].instance_name -cne 'DEV2022' -or $target[0].owned -ne 1 -or $target[0].compatibility_level -ne 160 -or $target[0].collation_name -cne 'Vietnamese_100_CI_AS_SC'){throw 'Unexpected database identity/owner.'}
 $marker=@(Read-ShcnRows "SELECT COUNT_BIG(*) amount FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1'")
 if($marker[0].amount -ne 1){throw 'CTSV DEV marker required.'}
 $history=@(Read-ShcnRows "SELECT version,script,checksum,success FROM dbo.flyway_schema_history ORDER BY installed_rank")
 if(@($history|Where-Object {-not $_.success}).Count -ne 0 -or @($history|Where-Object {$_.version -ceq '127' -and $_.script -ceq 'V127__shcn_authz_catalog.sql'}).Count -ne 1){throw 'Applied V127 SHCN catalog required; this tool never runs migration.'}
 $source=@(Read-ShcnRows "SELECT id FROM dbo.he_thong_ngoai WHERE ma=N'DEV-SIS-SYNC' AND loai_he_thong=N'SIS' AND dang_hoat_dong=1")
 if($source.Count -ne 1){throw 'One active configured SIS source required.'}
 $script:shcnSourceId=[long]$source[0].id
 $checkpoints=@(Read-ShcnRows 'SELECT source_epoch,ct_version,dang_ghi_do,ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=@p0' @($shcnSourceId))
 if($checkpoints.Count -ne 27 -or @($checkpoints|Where-Object {$_.dang_ghi_do -or $null -ne $_.ma_loi_cuoi -or [string]$_.source_epoch -cne '8d562d07-9e01-433e-819c-f811e843857b'}).Count -ne 0 -or @($checkpoints.ct_version|Select-Object -Unique).Count -ne 1){throw 'Verified clean SIS baseline with the reviewed epoch required.'}
 $catalog=@(Read-ShcnRows @'
SELECT r.ma role_code,q.ma permission_code,q.chi_doc,q.dang_hoat_dong permission_active,r.dang_hoat_dong role_active,
c.pham_vi_yeu_cau ceiling_scope,t.pham_vi_yeu_cau template_scope
FROM dbo.quyen q JOIN dbo.vai_tro_tran_quyen c ON c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'SHCN'
JOIN dbo.vai_tro r ON r.id=c.vai_tro_id
LEFT JOIN dbo.vai_tro_quyen t ON t.quyen_id=q.id AND t.vai_tro_id=r.id AND t.ma_phan_he_ap_dung=N'SHCN'
WHERE q.ma_phan_he=N'SHCN' ORDER BY r.ma,q.ma
'@)
 $expected=@{cv_ctsv=6;pho_truong_phong=2;pho_hieu_truong=1;khoa=2;gvcn=2;lop_truong=1;sinh_vien=1}
 $secretaryCatalog=@($history|Where-Object {$_.version -ceq '141' -and $_.script -ceq 'V141__shcn_secretary_authz_permission.sql'}).Count -eq 1
 if($secretaryCatalog){$expected.khoa=3}
 $expectedCount=if($secretaryCatalog){16}else{15}
 if($catalog.Count -ne $expectedCount){throw "Exactly the reviewed $expectedCount SHCN catalog entries required."}
 foreach($role in $expected.Keys){if(@($catalog|Where-Object {$_.role_code -ceq $role}).Count -ne $expected[$role]){throw "Unexpected catalog for $role"}}
 if(@($catalog|Where-Object {-not $_.permission_active -or -not $_.role_active -or $null -eq $_.template_scope -or $_.ceiling_scope -cne $_.template_scope}).Count){throw 'Catalog/template is disabled or changed. No automatic re-enable/restore.'}
 Save-ShcnEvidence 'target-and-catalog' @{target=$target[0];history=$history;catalog=$catalog;sourceId=$shcnSourceId;checkpoints=$checkpoints}
}
function Invoke-ShcnApi([string]$Method,[string]$Path,[string]$Token='',$Body=$null,[hashtable]$Extra=@{}){
 if($Path -notmatch '^/api/[a-zA-Z0-9_/?=&.%:+,{}-]+$' -or $Path.Contains('..') -or $Path.Contains('://')){throw 'Only local API paths are supported.'}
 $headers=@{Origin=$shcnOrigin;'X-CSRF-Protection'='1'}
 if($Token){$headers.Authorization='Bearer '+$Token}
 foreach($k in $Extra.Keys){if($k -in @('Authorization','Origin')){throw 'Protected HTTP header.'};$headers[$k]=$Extra[$k]}
 $args=@{Uri=$shcnBase+$Path;Method=$Method;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=45}
 if($null -ne $Body){$args.ContentType='application/json';$args.Body=[Text.Encoding]::UTF8.GetBytes(($Body|ConvertTo-Json -Depth 20 -Compress))}
 $r=Invoke-WebRequest @args
 $data=if($r.RawContentLength){$raw=if($r.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($r.Content)}else{[string]$r.Content};$raw|ConvertFrom-Json -AsHashtable}else{$null}
 $code=if($data -is [Collections.IDictionary] -and $data.Contains('errorCode')){[string]$data.errorCode}elseif($data -is [Collections.IDictionary] -and $data.Contains('code')){[string]$data.code}else{''}
 $script:shcnHttpEvents.Add(@{method=$Method;path=$Path;status=[int]$r.StatusCode;code=$code;timeUtc=[DateTime]::UtcNow.ToString('o')})
 @{Status=[int]$r.StatusCode;Body=$data;ETag=[string]$r.Headers['ETag']}
}
function Assert-ShcnResponse($Response,[int[]]$Expected,[string]$Label){
 if($Response.Status -notin $Expected){
  $code=if($Response.Body -is [Collections.IDictionary]){[string]$Response.Body['errorCode']}else{''}
  throw "$Label HTTP $($Response.Status) $code; credentials and raw response omitted."
 }
}
function Get-ShcnEncryptedPassword([string]$Username){
 foreach($kind in @('admin','specialist','student')){if($shcnConfig.Accounts.$kind.Username -ceq $Username){return [string]$shcnConfig.Accounts.$kind.Password}}
 if($Username -in @('dev.phophong','dev.bgh')){
  $vault=Get-Content -LiteralPath (Join-Path $shcnHome 'shcn-leader-accounts.dpapi.json') -Raw|ConvertFrom-Json -AsHashtable
  if($vault.Package -cne 'ctsv.shcn.dev.leader-accounts' -or -not $vault.Accounts.Contains($Username)){throw 'Existing owned leader credential store required.'}
  return [string]$vault.Accounts[$Username].Password
 }
 if($Username -in @('dev.giangvien','dev.truongkhoa','dev.loptruong','dev.shcn.sinhvien')){return [string]$shcnConfig.Accounts.admin.Password}
 if($Username -in @('dev.loptruong.a2','dev.loptruong.b','dev.shcn.s03','dev.shcn.s04','dev.shcn.s06','dev.shcn.s07','dev.shcn.s09')){
  $vault=Get-Content -LiteralPath (Join-Path $shcnHome 'shcn-publish-accounts.dpapi.json') -Raw|ConvertFrom-Json -AsHashtable
  if($vault.Package -cne 'ctsv.shcn.dev.publish-accounts' -or [IO.Path]::GetFullPath($vault.Root) -cne $shcnRoot){throw 'Existing owned participant credential store required.'}
  return [string]$vault.Password
 }
 $directory=Join-Path $shcnHome 'shcn-sis-accounts-v1'
 if(Test-Path -LiteralPath $directory){
  foreach($file in @(Get-ChildItem -LiteralPath $directory -Filter '*.intent.json'|Sort-Object Name)){
   $vault=Get-Content -LiteralPath $file.FullName -Raw|ConvertFrom-Json -AsHashtable
   if($vault.package -cne 'ctsv.shcn.sis-accounts' -or [IO.Path]::GetFullPath($vault.root) -cne $shcnRoot){throw 'Foreign SIS credential intent.'}
   foreach($item in $vault.items){if($item.username -ceq $Username){return [string]$item.protectedPassword}}
  }
 }
 throw 'No reviewed existing credential mapping. This tool never resets passwords.'
}
function Get-ShcnToken([string]$Username){
 if($script:shcnTokens.ContainsKey($Username)){return [string]$script:shcnTokens[$Username]}
 $password=Open-DevSecret (Get-ShcnEncryptedPassword $Username)
 try{$r=Invoke-ShcnApi POST '/api/xac-thuc/dang-nhap' '' @{username=$Username;password=$password}}finally{$password=$null}
 Assert-ShcnResponse $r @(200) "Login $Username"
 if(-not $r.Body.accessToken){throw 'Missing access token.'}
 $script:shcnTokens[$Username]=[string]$r.Body.accessToken
 return [string]$r.Body.accessToken
}
function Get-ShcnAccount([string]$Username){
 $rows=@(Read-ShcnRows @'
SELECT LOWER(CONVERT(varchar(36),a.ID)) account_id,a.TenDangNhap username,u.id user_id,u.dang_hoat_dong user_active,a.TrangThai account_active
FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID)
 AND d.ma_nha_cung_cap=@p0 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.nguoi_dung u ON u.id=d.nguoi_dung_id AND u.thoi_diem_xoa IS NULL WHERE a.TenDangNhapChuanHoa=@p1
'@ @($shcnBase,$Username))
 if($rows.Count -ne 1 -or -not $rows[0].user_active -or -not $rows[0].account_active){throw "One active verified DEV identity required: $Username"}
 return $rows[0]
}
function Close-ShcnTask {
 Save-ShcnEvidence 'http-events-last' $script:shcnHttpEvents.ToArray()
 $script:shcnTokens.Clear()
 $shcnDb.Dispose()
}
