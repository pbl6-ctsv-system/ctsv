#requires -Version 7.0
[CmdletBinding()]
param(
    [string]$DatabaseName = 'ctsv_dev',
    [string]$CsvPath = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../NGHIEP_VU/db_ref/DataGVien1/tmLopHP.csv')),
    [string[]]$Semesters = @(),
    [ValidateSet('Stop','Skip','AllowNull')][string]$EmptyTeacherPolicy = 'Stop',
    [ValidateRange(0,65535)][int]$SqlPort = 0,
    [switch]$Preview
)
$ErrorActionPreference = 'Stop'

function Read-ShcnLopHocPhanCsv {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$Path, [string[]]$Semesters = @(),
          [ValidateSet('Stop','Skip','AllowNull')][string]$EmptyTeacherPolicy = 'Stop')
    $selected = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($semester in $Semesters) {
        foreach ($code in $semester.Split(',')) {
            if ($code.Trim().Length -ne 4) { throw 'Each semester filter must contain exactly four characters.' }
            [void]$selected.Add($code.Trim())
        }
    }
    $records = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::OrdinalIgnoreCase)
    $stats = [ordered]@{Read=0;Duplicates=0;Invalid=0;Filtered=0;EmptyTeacher=0;Selected=0}
    $parser = [Microsoft.VisualBasic.FileIO.TextFieldParser]::new(
        [IO.Path]::GetFullPath($Path), [Text.UTF8Encoding]::new($false,$true), $true)
    $parser.TextFieldType = [Microsoft.VisualBasic.FileIO.FieldType]::Delimited
    $parser.SetDelimiters(',')
    $parser.HasFieldsEnclosedInQuotes = $true
    $parser.TrimWhiteSpace = $false
    try {
        while (-not $parser.EndOfData) {
            $line = $parser.LineNumber
            $stats.Read++
            try { $fields = $parser.ReadFields() }
            catch [Microsoft.VisualBasic.FileIO.MalformedLineException] {
                $stats.Invalid++; Write-Warning "Skipping malformed CSV record at line $line."; continue
            }
            $sourceId = 0L
            if ($fields.Length -lt 6 -or -not [long]::TryParse($fields[0], [ref]$sourceId) -or $sourceId -lt 0) {
                $stats.Invalid++; Write-Warning "Skipping CSV record with missing fields/invalid source ID at line $line."; continue
            }
            $code = $fields[1].Trim()
            $name = $fields[2]
            $teacher = $fields[5].Trim()
            if ($code.Length -lt 11 -or $code.Length -gt 128 -or $teacher.Length -gt 32 -or $name.Length -gt 300) {
                $stats.Invalid++; Write-Warning "Skipping CSV record with invalid field length at line $line."; continue
            }
            $semester = $code.Substring(7,4)
            if ($selected.Count -gt 0 -and -not $selected.Contains($semester)) { $stats.Filtered++; continue }
            if ([string]::IsNullOrWhiteSpace($teacher)) {
                $stats.EmptyTeacher++
                if ($EmptyTeacherPolicy -eq 'Stop') {
                    throw "Empty MaGV at line $line. Real import is deferred until the owner chooses -EmptyTeacherPolicy Skip or AllowNull."
                }
                if ($EmptyTeacherPolicy -eq 'Skip') {
                    $stats.Invalid++; Write-Warning "Skipping CSV record with empty MaGV at line $line."; continue
                }
                $teacher = $null
            }
            $row = [pscustomobject]@{SourceId=$sourceId;Code=$code;Semester=$semester;Name=$name;Teacher=$teacher;ConflictingMaximum=$false}
            if ($records.ContainsKey($code)) {
                $stats.Duplicates++
                $previous = $records[$code]
                if ($sourceId -lt $previous.SourceId) { continue }
                if ($sourceId -eq $previous.SourceId) {
                    if ($name -cne $previous.Name -or $teacher -cne $previous.Teacher) {
                        $previous.ConflictingMaximum = $true
                    }
                    continue
                }
            }
            $records[$code] = $row
        }
    } finally { $parser.Dispose() }
    foreach ($row in $records.Values) {
        if ($row.ConflictingMaximum) { throw "Conflicting records share the maximum source ID for course $($row.Code); review the CSV." }
    }
    $stats.Selected = $records.Count
    return @{Rows=@($records.Values);Statistics=$stats}
}

function Assert-ShcnLopHocPhanImportTarget {
    param([Parameter(Mandatory)][Data.SqlClient.SqlConnection]$Connection)
    $command = $Connection.CreateCommand()
    $command.CommandText = @'
SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
       SUSER_SNAME(owner_sid),SUSER_SNAME(),CONVERT(int,compatibility_level),collation_name,
       (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner'),
       (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_phase1_owner'),
       OBJECT_ID(N'shcn.shcn_lop_hoc_phan',N'U')
FROM sys.databases WHERE database_id=DB_ID()
'@
    try {
        $reader = $command.ExecuteReader()
        try {
            if (-not $reader.Read()) { throw 'Cannot verify the import database.' }
            $name = $reader.GetString(0)
            $dev = $name -ceq 'ctsv_dev' -and -not $reader.IsDBNull(6) -and $reader.GetString(6) -ceq 'ctsv-local-dev-v1'
            $test = $name -cmatch '^ctsv_shcn_(rbac|fresh|persistence)_test_[A-Za-z0-9_]+$' -and
                -not $reader.IsDBNull(7) -and $reader.GetString(7) -ceq 'SHCN-P0-02'
            if ((-not $dev -and -not $test) -or $reader.GetString(1) -cne 'DEV2022' -or
                $reader.GetString(2) -cne $reader.GetString(3) -or $reader.GetInt32(4) -ne 160 -or
                $reader.GetString(5) -cne 'Vietnamese_100_CI_AS_SC' -or $reader.IsDBNull(8)) {
                throw 'Import database/instance/owner/marker/schema mismatch; no write is allowed.'
            }
        } finally { $reader.Dispose() }
    } finally { $command.Dispose() }
}

function Invoke-ShcnLopHocPhanMerge {
    param([Parameter(Mandatory)][Data.SqlClient.SqlConnection]$Connection,
          [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Rows)
    Assert-ShcnLopHocPhanImportTarget $Connection
    $transaction = $Connection.BeginTransaction([Data.IsolationLevel]::Serializable)
    $command = $Connection.CreateCommand()
    $command.Transaction = $transaction
    $command.CommandTimeout = 120
    try {
        $command.CommandText = @'
SET XACT_ABORT ON;
DECLARE @lock int;
EXEC @lock=sys.sp_getapplock @Resource=N'shcn.lop_hoc_phan.import',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000;
IF @lock<0 THROW 52011,'SHCN course import lock unavailable.',1;
CREATE TABLE #shcn_lop_hoc_phan_import(
 ma_lop_hoc_phan varchar(128) COLLATE DATABASE_DEFAULT NOT NULL PRIMARY KEY,
 ma_hoc_ky varchar(32) COLLATE DATABASE_DEFAULT NOT NULL,
 ten_lop_hoc_phan nvarchar(300) NULL,
 ma_giao_vien varchar(32) COLLATE DATABASE_DEFAULT NULL);
'@
        [void]$command.ExecuteNonQuery()
        $data = [Data.DataTable]::new()
        foreach ($column in @('ma_lop_hoc_phan','ma_hoc_ky','ten_lop_hoc_phan','ma_giao_vien')) {
            [void]$data.Columns.Add($column,[string])
        }
        foreach ($row in $Rows) {
            [void]$data.Rows.Add($row.Code,$row.Semester,
                $(if($null -eq $row.Name){[DBNull]::Value}else{$row.Name}),
                $(if($null -eq $row.Teacher){[DBNull]::Value}else{$row.Teacher}))
        }
        $bulk = [Data.SqlClient.SqlBulkCopy]::new($Connection,[Data.SqlClient.SqlBulkCopyOptions]::Default,$transaction)
        try {
            $bulk.DestinationTableName = '#shcn_lop_hoc_phan_import'
            $bulk.BulkCopyTimeout = 120
            foreach ($column in $data.Columns) { [void]$bulk.ColumnMappings.Add($column.ColumnName,$column.ColumnName) }
            $bulk.WriteToServer($data)
        } finally { $bulk.Dispose(); $data.Dispose() }
        $command.CommandText = @'
DECLARE @changes TABLE(action nvarchar(10));
MERGE shcn.shcn_lop_hoc_phan WITH(HOLDLOCK) AS target
USING #shcn_lop_hoc_phan_import AS source ON target.ma_lop_hoc_phan=source.ma_lop_hoc_phan
WHEN MATCHED AND EXISTS(
 SELECT CONVERT(varbinary(max),source.ma_hoc_ky),CONVERT(varbinary(max),source.ten_lop_hoc_phan),CONVERT(varbinary(max),source.ma_giao_vien)
 EXCEPT SELECT CONVERT(varbinary(max),target.ma_hoc_ky),CONVERT(varbinary(max),target.ten_lop_hoc_phan),CONVERT(varbinary(max),target.ma_giao_vien))
THEN UPDATE SET ma_hoc_ky=source.ma_hoc_ky,ten_lop_hoc_phan=source.ten_lop_hoc_phan,
 ma_giao_vien=source.ma_giao_vien,ngay_cap_nhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
WHEN NOT MATCHED THEN INSERT(ma_lop_hoc_phan,ma_hoc_ky,ten_lop_hoc_phan,ma_giao_vien,ngay_cap_nhat)
 VALUES(source.ma_lop_hoc_phan,source.ma_hoc_ky,source.ten_lop_hoc_phan,source.ma_giao_vien,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
OUTPUT $action INTO @changes;
SELECT COUNT(CASE WHEN action=N'INSERT' THEN 1 END) inserted,
       COUNT(CASE WHEN action=N'UPDATE' THEN 1 END) updated FROM @changes;
DROP TABLE #shcn_lop_hoc_phan_import;
'@
        $reader = $command.ExecuteReader()
        try {
            if (-not $reader.Read()) { throw 'Import did not return a result.' }
            $result = [ordered]@{Inserted=$reader.GetInt32(0);Updated=$reader.GetInt32(1);Unchanged=0}
        } finally { $reader.Dispose() }
        $result.Unchanged = $Rows.Count - $result.Inserted - $result.Updated
        $transaction.Commit()
        return $result
    } catch {
        if ($transaction.Connection) { $transaction.Rollback() }
        throw
    } finally { $command.Dispose(); $transaction.Dispose() }
}

# Dot-sourcing exposes pure parsing and guarded merge for tests; it performs no I/O itself.
if ($MyInvocation.InvocationName -eq '.') { return }
$import = Read-ShcnLopHocPhanCsv -Path $CsvPath -Semesters $Semesters -EmptyTeacherPolicy $EmptyTeacherPolicy
if ($Preview) { $import.Statistics | ConvertTo-Json; return }
if ($DatabaseName -cne 'ctsv_dev' -and $DatabaseName -cnotmatch '^ctsv_shcn_(rbac|fresh|persistence)_test_[A-Za-z0-9_]+$') {
    throw 'Only guarded CTSV DEV or SHCN test databases are supported.'
}
if ($SqlPort -eq 0) {
    $SqlPort = [int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
}
if ($SqlPort -lt 1 -or $SqlPort -gt 65535) { throw 'Verified DEV2022 TCP port required.' }
$connection = [Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$SqlPort;Database=$DatabaseName;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5")
try {
    $connection.Open()
    $changes = Invoke-ShcnLopHocPhanMerge -Connection $connection -Rows $import.Rows
    [ordered]@{Database=$DatabaseName;Statistics=$import.Statistics;Changes=$changes} | ConvertTo-Json -Depth 4
} finally { $connection.Dispose() }
