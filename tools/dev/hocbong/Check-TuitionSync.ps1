#requires -Version 7.0
[CmdletBinding()]
param([ValidateRange(0,65535)][int]$SqlPort=0,[string]$SourceCode='DEV-SIS-SYNC')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot '../Dev.Common.ps1')
if($SqlPort -eq 0){$SqlPort=Get-Dev2022Port}

# DEV-only verification. Never seeds, migrates, repairs checkpoints or prints student identifiers.
function Open-TuitionDevDatabase([string]$Database,[string]$MarkerName,[string]$MarkerValue){
    if($Database -notin @('sis_dev','ctsv_dev')){throw 'Only the two owned DEV databases are allowed'}
    $connection=[System.Data.SqlClient.SqlConnection]::new("Server=tcp:127.0.0.1,$SqlPort;Database=$Database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=10;")
    try{
        $connection.Open();$command=$connection.CreateCommand()
        $command.CommandText=@'
SELECT IIF(DB_NAME()=@db AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022'
 AND owner_sid=SUSER_SID() AND IS_MEMBER('db_owner')=1 AND compatibility_level=160
 AND collation_name=N'Vietnamese_100_CI_AS_SC'
 AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=@marker AND CONVERT(nvarchar(128),value)=@value),1,0)
FROM sys.databases WHERE database_id=DB_ID();
'@
        [void]$command.Parameters.AddWithValue('@db',$Database)
        [void]$command.Parameters.AddWithValue('@marker',$MarkerName)
        [void]$command.Parameters.AddWithValue('@value',$MarkerValue)
        if($command.ExecuteScalar() -ne 1){throw "DEV guard mismatch: $Database"}
        $command.Dispose();return $connection
    }catch{$connection.Dispose();throw}
}
$source=$null;$target=$null
try{
    $source=Open-TuitionDevDatabase sis_dev sis_dev_owner sis-local-dev-v1
    $target=Open-TuitionDevDatabase ctsv_dev ctsv_dev_owner ctsv-local-dev-v1
    $query=$target.CreateCommand();$query.CommandTimeout=60
    $query.CommandText=@'
SET NOCOUNT ON;
DECLARE @source bigint=(SELECT id FROM dbo.he_thong_ngoai WHERE ma=@code AND dang_hoat_dong=1);
IF @source IS NULL THROW 51391,'Active tuition source registry is missing.',1;
WITH paid AS (
 SELECT HoSoSVID,CASE WHEN RIGHT(IDCode,2)='21' THEN LEFT(IDCode,LEN(IDCode)-2)+'20' ELSE IDCode END AS semester,
 SUM(COALESCE(HocPhiNop,CONVERT(decimal(28,10),0))) AS paid
 FROM sis_dev.dbo.HocPhiNop GROUP BY HoSoSVID,CASE WHEN RIGHT(IDCode,2)='21' THEN LEFT(IDCode,LEN(IDCode)-2)+'20' ELSE IDCode END
), due AS (
 SELECT HoSoSVID,CASE WHEN RIGHT(IDCode,2)='21' THEN LEFT(IDCode,LEN(IDCode)-2)+'20' ELSE IDCode END AS semester,
 SUM(COALESCE(SoTien,CONVERT(decimal(28,10),0))) AS due
 FROM sis_dev.dbo.HocPhiCanNop GROUP BY HoSoSVID,CASE WHEN RIGHT(IDCode,2)='21' THEN LEFT(IDCode,LEN(IDCode)-2)+'20' ELSE IDCode END
), merged AS (
 SELECT COALESCE(p.HoSoSVID,d.HoSoSVID) AS student,COALESCE(p.semester,d.semester) AS semester,
 COALESCE(p.paid,0) AS paid,COALESCE(d.due,0) AS due,
 IIF(p.HoSoSVID IS NULL,1,0) AS dueOnly,IIF(d.HoSoSVID IS NULL,1,0) AS paidOnly
 FROM paid p FULL JOIN due d ON d.HoSoSVID=p.HoSoSVID AND d.semester=p.semester
), mapped AS (
 SELECT m.*,s.id AS studentId,h.id AS semesterId
 FROM merged m
 LEFT JOIN dbo.sinh_vien s ON s.he_thong_nguon_id=@source AND s.ma_dinh_danh_ben_ngoai=CONVERT(nvarchar(128),m.student) AND s.dang_hien_dien_nguon=1
 LEFT JOIN dbo.hoc_ky h ON h.he_thong_nguon_id=@source AND h.ma=m.semester AND h.dang_hien_dien_nguon=1
)
SELECT COUNT_BIG(*) AS groups,
 COALESCE(SUM(CONVERT(bigint,m.paidOnly)),0) AS paidOnlyGroups,COALESCE(SUM(CONVERT(bigint,m.dueOnly)),0) AS dueOnlyGroups,
 COALESCE(SUM(IIF(m.due<0,CONVERT(bigint,1),0)),0) AS negativeDueGroups,
 COALESCE(SUM(IIF(m.paid<0,CONVERT(bigint,1),0)),0) AS negativePaidGroups,
 COALESCE(SUM(IIF(m.studentId IS NULL OR m.semesterId IS NULL,CONVERT(bigint,1),0)),0) AS missingParents,
 COALESCE(SUM(IIF(t.id IS NULL,CONVERT(bigint,1),0)),0) AS missingTargets,
 COALESCE(SUM(IIF(t.id IS NOT NULL AND (t.hoc_phi IS NULL OR t.hoc_phi_da_nop IS NULL OR t.hoc_phi<>m.due OR t.hoc_phi_da_nop<>m.paid
 OR t.phien_ban_anh_xa IS NULL OR t.phien_ban_anh_xa<>N'tuition-full-sum-21-to-20-1'),CONVERT(bigint,1),0)),0) AS mismatchedTargets,
 (SELECT COUNT_BIG(*) FROM dbo.hoc_phi_sinh_vien_ky WHERE he_thong_nguon_id=@source AND dang_hien_dien_nguon=1) AS presentTargets
FROM mapped m LEFT JOIN dbo.hoc_phi_sinh_vien_ky t ON t.sinh_vien_id=m.studentId AND t.hoc_ky_id=m.semesterId
 AND t.he_thong_nguon_id=@source AND t.dang_hien_dien_nguon=1;
SELECT tai_nguyen,CONVERT(varchar(36),source_epoch) AS epoch,ct_version
FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=@source AND tai_nguyen IN(N'tuition-paid-lines',N'tuition-due-lines') ORDER BY tai_nguyen;
'@
    [void]$query.Parameters.AddWithValue('@code',$SourceCode)
    $adapter=[System.Data.SqlClient.SqlDataAdapter]::new($query);$data=[System.Data.DataSet]::new()
    [void]$adapter.Fill($data)
    $row=$data.Tables[0].Rows[0];$checkpoints=$data.Tables[1].Rows
    if($row.missingParents -ne 0 -or $row.missingTargets -ne 0 -or $row.mismatchedTargets -ne 0 -or $row.presentTargets -ne $row.groups){
        throw "Tuition reconciliation failed: parents=$($row.missingParents), missing=$($row.missingTargets), mismatched=$($row.mismatchedTargets), expected=$($row.groups), actual=$($row.presentTargets)"
    }
    if($checkpoints.Count -ne 2 -or $checkpoints[0].IsNull('epoch') -or $checkpoints[0].IsNull('ct_version') -or
        $checkpoints[0].epoch -ne $checkpoints[1].epoch -or $checkpoints[0].ct_version -ne $checkpoints[1].ct_version){
        throw 'Tuition pair checkpoints are missing or inconsistent'
    }
    [pscustomobject]@{status='PASS';sourceDatabase='sis_dev';targetDatabase='ctsv_dev';groups=[long]$row.groups;
        paidOnlyGroups=[long]$row.paidOnlyGroups;dueOnlyGroups=[long]$row.dueOnlyGroups;
        negativeDueGroups=[long]$row.negativeDueGroups;negativePaidGroups=[long]$row.negativePaidGroups;
        mismatchedTargets=[long]$row.mismatchedTargets;checkpointVersion=[long]$checkpoints[0].ct_version}
}finally{
    if($null -ne $source){$source.Dispose()}
    if($null -ne $target){$target.Dispose()}
}
