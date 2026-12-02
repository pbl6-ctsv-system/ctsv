#requires -Version 7.0
[CmdletBinding()]
param([switch]$SqlIntegration,[string]$DatabaseName,[int]$SqlPort)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Import-ShcnLopHocPhan.ps1') -DatabaseName $DatabaseName -SqlPort $SqlPort
$passed = 0
function Assert-Import([bool]$Condition,[string]$Message) {
    if (-not $Condition) { throw $Message }
    $script:passed++
}
function Reject-Import([scriptblock]$Action,[string]$Message) {
    $rejected = $false
    try { [void](&$Action) } catch { $rejected = $true }
    Assert-Import $rejected $Message
}
$folder = Join-Path ([IO.Path]::GetTempPath()) ('shcn-import-' + [guid]::NewGuid().ToString('N'))
[void](New-Item -ItemType Directory -Path $folder)
$file = Join-Path $folder 'synthetic.csv'
try {
    $csv = @'
9,12345672610-A,"Lập trình, hướng đối tượng",x,x,GV009
2,12345672610-A,Cũ,x,x,GV002
12,12345672610-A,"GDTC 3 Nữ
Đề án Tốt nghiệp",x,x,GV012
4,12345672620-B,Môn học khác,x,x,GV004
5,short,Quá ngắn,x,x,GV005
bad-id,12345672610-C,ID sai,x,x,GV006
'@
    [IO.File]::WriteAllText($file,$csv,[Text.UTF8Encoding]::new($false))
    $result = Read-ShcnLopHocPhanCsv $file -WarningAction SilentlyContinue
    Assert-Import ($result.Statistics.Read -eq 6) 'CSV must read logical records, including quoted newlines.'
    Assert-Import ($result.Statistics.Duplicates -eq 2) 'All duplicate course records must be counted.'
    Assert-Import ($result.Statistics.Invalid -eq 2) 'Short course code and invalid ID must be skipped.'
    Assert-Import ($result.Rows.Count -eq 2) 'Expected exactly two unique courses.'
    $kept = @($result.Rows | Where-Object Code -ceq '12345672610-A')[0]
    Assert-Import ($kept.SourceId -eq 12 -and $kept.Teacher -ceq 'GV012') 'Highest numeric source ID must win.'
    Assert-Import ($kept.Name -ceq "GDTC 3 Nữ`nĐề án Tốt nghiệp") 'UTF-8 and quoted multiline names must be preserved.'
    Assert-Import ($kept.Semester -ceq '2610') 'Semester must use Substring(7,4).'
    $filtered = Read-ShcnLopHocPhanCsv $file -Semesters @('2610') -WarningAction SilentlyContinue
    Assert-Import ($filtered.Rows.Count -eq 1 -and $filtered.Statistics.Filtered -eq 1) 'Semester filter must exclude other terms.'
    $both = Read-ShcnLopHocPhanCsv $file -Semesters @('2610,2620') -WarningAction SilentlyContinue
    Assert-Import ($both.Rows.Count -eq 2) 'Comma-separated semester filters must work.'
    Reject-Import { Read-ShcnLopHocPhanCsv $file -Semesters @('261') } 'Invalid semester filter must stop.'
    $repeat = Read-ShcnLopHocPhanCsv $file -WarningAction SilentlyContinue
    Assert-Import (($repeat.Rows | Sort-Object Code | ConvertTo-Json -Compress) -ceq
        ($result.Rows | Sort-Object Code | ConvertTo-Json -Compress)) 'Repeated parsing must produce identical data.'

    [IO.File]::WriteAllText($file,'1,12345672610-A,"Lập trình, hướng đối tượng",x,x,GV001',[Text.UTF8Encoding]::new($false))
    Assert-Import ((Read-ShcnLopHocPhanCsv $file).Rows[0].Name -ceq 'Lập trình, hướng đối tượng') 'Quoted comma must remain inside its field.'
    [IO.File]::WriteAllText($file,'1,12345672610-A,Thiếu GV,x,x,',[Text.UTF8Encoding]::new($false))
    Reject-Import { Read-ShcnLopHocPhanCsv $file } 'Empty teacher policy must require an owner decision by default.'
    Assert-Import ((Read-ShcnLopHocPhanCsv $file -EmptyTeacherPolicy Skip -WarningAction SilentlyContinue).Rows.Count -eq 0) 'Skip empty teacher explicitly.'
    Assert-Import ($null -eq (Read-ShcnLopHocPhanCsv $file -EmptyTeacherPolicy AllowNull).Rows[0].Teacher) 'Nullable teacher must be explicit.'
    [IO.File]::WriteAllText($file,('1,' + ('A' * 129) + ',Dài,x,x,GV001'),[Text.UTF8Encoding]::new($false))
    Assert-Import ((Read-ShcnLopHocPhanCsv $file -WarningAction SilentlyContinue).Statistics.Invalid -eq 1) 'Overlong course code must be skipped.'
    [IO.File]::WriteAllText($file,('1,12345672610-A,Dài,x,x,' + ('G' * 33)),[Text.UTF8Encoding]::new($false))
    Assert-Import ((Read-ShcnLopHocPhanCsv $file -WarningAction SilentlyContinue).Statistics.Invalid -eq 1) 'Overlong teacher code must be skipped.'
    [IO.File]::WriteAllText($file,"9,12345672610-A,A,x,x,GV001`n9,12345672610-A,B,x,x,GV002",[Text.UTF8Encoding]::new($false))
    Reject-Import { Read-ShcnLopHocPhanCsv $file } 'Conflicting maximum source IDs must not silently overwrite data.'
    [IO.File]::AppendAllText($file,"`n10,12345672610-A,C,x,x,GV003",[Text.UTF8Encoding]::new($false))
    Assert-Import ((Read-ShcnLopHocPhanCsv $file).Rows[0].SourceId -eq 10) 'A later higher source ID resolves conflicting older duplicates.'

    if ($SqlIntegration) {
        if ($DatabaseName -cnotmatch '^ctsv_shcn_(rbac|fresh|persistence)_test_[A-Za-z0-9_]+$' -or $SqlPort -lt 1 -or $SqlPort -gt 65535) {
            throw 'SQL integration requires an explicitly named SHCN test database and TCP port; DEV is forbidden.'
        }
        $connection = [Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$SqlPort;Database=$DatabaseName;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5")
        try {
            $connection.Open()
            Assert-ShcnLopHocPhanImportTarget $connection
            $token = [guid]::NewGuid().ToString('N')
            $courseCode = "SYNCSV-2610-$token"
            [IO.File]::WriteAllText($file,
                "11,$courseCode,Cũ,x,x,GV011`n3,$courseCode,Cũ hơn,x,x,GV003`n12,$courseCode,`"Lập trình, dữ liệu giả`",x,x,GV012",
                [Text.UTF8Encoding]::new($false))
            $parsed = Read-ShcnLopHocPhanCsv $file
            $rows = $parsed.Rows
            Assert-Import ($parsed.Statistics.Duplicates -eq 2 -and $rows[0].Teacher -ceq 'GV012') 'SQL fixture must pass through CSV deduplication first.'
            $first = Invoke-ShcnLopHocPhanMerge $connection $rows
            $again = Read-ShcnLopHocPhanCsv $file
            $second = Invoke-ShcnLopHocPhanMerge $connection $again.Rows
            Assert-Import ($first.Inserted -eq 1 -and $first.Updated -eq 0) 'First SQL import inserts once.'
            Assert-Import ($second.Inserted -eq 0 -and $second.Updated -eq 0 -and $second.Unchanged -eq 1) 'Repeated SQL import must be a no-op.'
            [IO.File]::WriteAllText($file,"13,$courseCode,Đề án Tốt nghiệp — dữ liệu giả,x,x,GV012",[Text.UTF8Encoding]::new($false))
            $changed = Read-ShcnLopHocPhanCsv $file
            $rows = $changed.Rows
            $third = Invoke-ShcnLopHocPhanMerge $connection $rows
            Assert-Import ($third.Inserted -eq 0 -and $third.Updated -eq 1) 'Changed metadata updates the same course.'
            $query = $connection.CreateCommand()
            try {
                $query.CommandText = 'SELECT COUNT(*) FROM shcn.shcn_lop_hoc_phan WHERE ma_lop_hoc_phan=@code AND ten_lop_hoc_phan=@name'
                [void]$query.Parameters.AddWithValue('@code',$rows[0].Code)
                [void]$query.Parameters.AddWithValue('@name',$rows[0].Name)
                Assert-Import ([int]$query.ExecuteScalar() -eq 1) 'SQL import preserves Unicode and unique identity.'
                $query.CommandText = 'DELETE shcn.shcn_lop_hoc_phan WHERE ma_lop_hoc_phan=@code AND ten_lop_hoc_phan=@name'
                [void]$query.ExecuteNonQuery()
            } finally { $query.Dispose() }
        } finally { $connection.Dispose() }
    }
} finally {
    if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    Remove-Item -LiteralPath $folder
}
Write-Output "SHCN import checks passed: $passed; SQL integration enabled: $([bool]$SqlIntegration)."
