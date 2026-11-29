param([Parameter(Mandatory=$true)][ValidateSet('before','after')][string]$Stage)
$ErrorActionPreference='Stop'
$p12Out=Join-Path $PSScriptRoot '../../target/p12-dev';New-Item -ItemType Directory -Path $p12Out -Force|Out-Null
$p12Query=@'
SET NOCOUNT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022' THROW 51999,N'Wrong DEV target',1;
SELECT 'yeu_cau_ky' objectName,COUNT_BIG(*) [row_count],CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.yeu_cau_ky ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) digest FROM dbo.yeu_cau_ky
UNION ALL SELECT 'buoc_ky',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.buoc_ky ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.buoc_ky
UNION ALL SELECT 'bien_nhan_ky',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.bien_nhan_ky ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.bien_nhan_ky
UNION ALL SELECT 'tep_ket_qua_ky',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.tep_ket_qua_ky ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.tep_ket_qua_ky
UNION ALL SELECT 'tep_dinh_kem',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.tep_dinh_kem ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.tep_dinh_kem
UNION ALL SELECT 'mghp_ho_so',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.mghp_ho_so ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.mghp_ho_so
UNION ALL SELECT 'mghp_phien_ban_ho_so',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.mghp_phien_ban_ho_so ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.mghp_phien_ban_ho_so
UNION ALL SELECT 'mghp_danh_gia_dieu_kien',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.mghp_danh_gia_dieu_kien ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.mghp_danh_gia_dieu_kien
UNION ALL SELECT 'mghp_dong_qd',COUNT_BIG(*),CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.mghp_dong_qd ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) FROM dbo.mghp_dong_qd;
'@
$p12Rows=& sqlcmd -S 'tcp:localhost,56826' -d ctsv_dev -E -C -W -s '|' -h-1 -b -Q $p12Query
if($LASTEXITCODE -ne 0){$p12Rows|Write-Output;throw 'Snapshot failed'}
$p12Rows|Set-Content -LiteralPath (Join-Path $p12Out "$Stage-digests.txt") -Encoding utf8
if($Stage -eq 'after'){
 $p12Before=Get-Content -LiteralPath (Join-Path $p12Out 'before-digests.txt');if(Compare-Object $p12Before $p12Rows){throw 'Existing signing/source data changed; inspect before continuing'}
 Write-Output 'All9 existing source/signing/file table digests preserved.'
}
$p12Rows
