#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply','status')][string]$Action='plan')
# Owner 16/12/2026: discard the old SHCN demo and bootstrap from the replacement SIS seed.
# No schema migration, checkpoint fabrication, account deletion or remote CA/storage operation.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest

function Get-DemoDeleteOrder([string[]]$Tables,[object[]]$References) {
    $remaining=[Collections.Generic.List[string]]::new()
    foreach($table in ($Tables|Sort-Object -Unique)){[void]$remaining.Add($table)}
    $order=[Collections.Generic.List[string]]::new()
    while($remaining.Count){
        $leaves=@($remaining|Where-Object {
            $parent=$_
            @($References|Where-Object {$_.Parent -eq $parent -and $_.Child -ne $parent -and $remaining.Contains($_.Child)}).Count -eq 0
        })
        if(-not $leaves.Count){throw 'Cross-table FK cycle; no automatic constraint disabling.'}
        foreach($leaf in $leaves){[void]$order.Add($leaf);[void]$remaining.Remove($leaf)}
    }
    return $order.ToArray()
}
function Assert-DemoIdentifier([string]$Name){if($Name -cnotmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected SQL identifier.'}}
function Invoke-ShcnSisDemoReset([string]$Mode){
    $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
    . (Join-Path $root 'tools/dev/Dev.Common.ps1')
    $homePath=Get-DevHome $root
    $config=Read-DevConfig $homePath
    if($config.Root -cne $root){throw 'DEV checkout mismatch.'}
    $port=Get-Dev2022Port
    $db=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$port;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;Application Name=SHCN SIS demo transition v1")
    $tx=$null
    $mutex=[Threading.Mutex]::new($false,'Local\CTSV-dev-sync-DEV2022');$locked=$false
    $folder=Join-Path $root '.local/shcn-sis-transition'
    $planFile=Join-Path $folder 'plan.json'
    $ledgerName='shcn_sis_transition_20261216_v1'
    function Rows([string]$sql,[object[]]$values=@(),[int]$timeout=30){
        $cmd=$db.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=$timeout
        if($tx){$cmd.Transaction=$tx}
        for($i=0;$i -lt $values.Count;$i++){[void]$cmd.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
        try{$reader=$cmd.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$cmd.Dispose()}
    }
    function Scalar([string]$sql,[object[]]$values=@(),[int]$timeout=30){$rows=@(Rows $sql $values $timeout);if($rows.Count -ne 1){throw 'Expected one scalar row.'};($rows[0].PSObject.Properties|Select-Object -First 1).Value}
    function SqlIds($ids){$items=@($ids|ForEach-Object{if([long]$_ -le 0){throw 'Invalid local ID.'};[long]$_});if(-not $items.Count){return 'NULL'};$items -join ','}
    function Fingerprint([string]$Table,[string]$Where='1=1'){
        $parts=$Table.Split('.');if($parts.Count -ne 2){throw 'Expected schema.table.'};foreach($part in $parts){Assert-DemoIdentifier $part}
        $keys=@(Rows 'SELECT c.name FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id WHERE i.object_id=OBJECT_ID(@p0) AND i.is_primary_key=1 ORDER BY ic.key_ordinal' @($Table))
        if(-not $keys.Count){throw "Missing primary key: $Table"}
        $order=($keys|ForEach-Object{Assert-DemoIdentifier $_.name;'t.['+$_.name+']'}) -join ','
        $hash=Scalar "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT t.* FROM [$($parts[0])].[$($parts[1])] t WHERE $Where ORDER BY $order FOR JSON PATH,INCLUDE_NULL_VALUES))),2) hash"
        $count=[long](Scalar "SELECT COUNT_BIG(*) n FROM [$($parts[0])].[$($parts[1])] t WHERE $Where")
        [ordered]@{Rows=$count;Hash=$hash}
    }
    function Assert-Target {
        $m=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")[0]
        if($m.dbname -cne 'ctsv_dev' -or $m.instance_name -cne 'DEV2022' -or $m.owned -ne 1 -or $m.compatibility_level -ne 160 -or $m.collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $m.marker -cne 'ctsv-local-dev-v1'){throw 'Exact DEV target/owner/marker mismatch.'}
        if([int](Scalar "SELECT COUNT(*) n FROM dbo.flyway_schema_history WHERE success=0") -ne 0 -or [int](Scalar "SELECT COUNT(*) n FROM dbo.flyway_schema_history WHERE version='103' AND success=1") -ne 1){throw 'Clean applied V103 required.'}
        if([int](Scalar "SELECT COUNT(*) n FROM dbo.he_thong_ngoai WHERE id=1 AND ma=N'DEV-SIS-SYNC' AND loai_he_thong=N'SIS' AND dang_hoat_dong=1") -ne 1){throw 'Reviewed source ID/code mismatch.'}
        if([long](Scalar 'SELECT COUNT_BIG(*) n FROM dbo.dong_bo_trang_thai') -ne 0){throw 'A sync state already exists; do not reset a synchronized database.'}
    }
    function Scope {
        $users=@(Rows 'SELECT nguoi_dung_id id FROM dbo.can_bo WHERE he_thong_nguon_id=1 AND nguoi_dung_id IS NOT NULL UNION SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE he_thong_nguon_id=1 AND nguoi_dung_id IS NOT NULL')
        $userIds=SqlIds @($users.id)
        $accounts=@(Rows "SELECT DISTINCT a.ID,a.TenDangNhap FROM dbo.dinh_danh_dang_nhap d JOIN dbo.TaiKhoan a ON a.ID=TRY_CONVERT(uniqueidentifier,d.ma_chu_the_dang_nhap) WHERE d.nguoi_dung_id IN($userIds)")
        $allowed=@('dev.giangvien','dev.truongkhoa','dev.thukykhoa','dev.loptruong','dev.loptruong.a2','dev.loptruong.b','dev.shcn.sinhvien','dev.shcn.s03','dev.shcn.s04','dev.shcn.s06','dev.shcn.s07','dev.shcn.s09')
        if($accounts.Count -ne 12 -or @($accounts|Where-Object{$_.TenDangNhap -cnotin $allowed}).Count){throw 'Unexpected demo account scope; keep all other identities.'}
        $accountIds=($accounts|ForEach-Object{"'"+([guid]$_.ID).ToString()+"'"}) -join ','
        [ordered]@{Users=$userIds;Accounts=$accountIds;AccountCount=$accounts.Count}
    }
    function Inventory($scope){
        $snap=[ordered]@{}
        foreach($table in $projections){$snap["dbo.$table"]=Fingerprint "dbo.$table" 't.he_thong_nguon_id=1'}
        foreach($table in $shcn){$snap["shcn.$table"]=Fingerprint "shcn.$table"}
        foreach($table in @('TaiKhoan','TaiKhoan_VaiTro','LienKetHoSo','phan_quyen_nguoi_dung','qua_trinh_cong_tac','thong_bao','doi_tuong_nhan_thong_bao','nguoi_nhan_thong_bao','van_ban','cong_sv_thong_tin_sv','yeu_cau_ky')){$snap["shared.$table"]=Fingerprint "dbo.$table"}
        $snap
    }
    function Protected($scope){
        $result=[ordered]@{}
        $changed=@($projections)+@('TaiKhoan','TaiKhoan_VaiTro','LienKetHoSo','phan_quyen_nguoi_dung','qua_trinh_cong_tac','thong_bao','doi_tuong_nhan_thong_bao','nguoi_nhan_thong_bao','van_ban','cong_sv_thong_tin_sv','yeu_cau_ky','NhatKyAuth','nhat_ky_thao_tac')
        foreach($table in @(Rows "SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID(N'dbo') ORDER BY name")){
            if($table.name -notin $changed){$result[$table.name]=Fingerprint ('dbo.'+$table.name)}
        }
        foreach($table in $projections){$result["local.$table"]=Fingerprint "dbo.$table" '(t.he_thong_nguon_id IS NULL OR t.he_thong_nguon_id<>1)'}
        $result['otherAccounts']=Fingerprint 'dbo.TaiKhoan' "t.ID NOT IN($($scope.Accounts))"
        $result['otherGrants']=Fingerprint 'dbo.phan_quyen_nguoi_dung' "ISNULL(t.ma_phan_he,N'')<>N'SHCN'"
        $result['otherDocuments']=Fingerprint 'dbo.van_ban' "ISNULL(t.ma_phan_he,N'')<>N'SHCN'"
        $result['otherSignRequests']=Fingerprint 'dbo.yeu_cau_ky' "NOT EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban p JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE p.id=t.phien_ban_van_ban_id AND v.ma_phan_he=N'SHCN')"
        $result
    }
    function Assert-Same($expected,$actual,[string]$Label){if(($expected|ConvertTo-Json -Depth 12 -Compress) -cne ($actual|ConvertTo-Json -Depth 12 -Compress)){throw "$Label changed; rollback/review required."}}
    try {
        try{$locked=$mutex.WaitOne(0)}catch [Threading.AbandonedMutexException]{$locked=$true};if(-not $locked){throw 'Another DEV sync operation is active.'}
        $db.Open()
        $done=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) ledger' @($ledgerName)
        if($done){Write-Output $done;return}
        Assert-Target
        $projections=@((Get-Content -LiteralPath (Join-Path $root 'src/main/resources/contracts/foundation-resources.json') -Raw|ConvertFrom-Json).target|Sort-Object -Unique)
        if($projections.Count -ne 25){throw 'Expected current 26-resource/25-target contract.'}
        foreach($table in $projections){Assert-DemoIdentifier $table}
        $shcn=@((Rows "SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID(N'shcn') ORDER BY name").name)
        if($shcn.Count -ne 14){throw 'Unexpected SHCN schema inventory.'}
        $references=@(Rows "SELECT OBJECT_SCHEMA_NAME(f.parent_object_id) ChildSchema,OBJECT_NAME(f.parent_object_id) Child,pc.name ChildColumn,OBJECT_SCHEMA_NAME(f.referenced_object_id) ParentSchema,OBJECT_NAME(f.referenced_object_id) Parent,rc.name ParentColumn FROM sys.foreign_keys f JOIN sys.foreign_key_columns fc ON fc.constraint_object_id=f.object_id JOIN sys.columns pc ON pc.object_id=fc.parent_object_id AND pc.column_id=fc.parent_column_id JOIN sys.columns rc ON rc.object_id=fc.referenced_object_id AND rc.column_id=fc.referenced_column_id")
        $scope=Scope
        $inventory=Inventory $scope
        $triggers=@(Rows "SELECT t.name TriggerName,OBJECT_NAME(t.parent_id) TableName,t.is_disabled Disabled,CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),m.definition)),2) DefinitionHash FROM sys.triggers t JOIN sys.sql_modules m ON m.object_id=t.object_id WHERE OBJECT_SCHEMA_NAME(t.parent_id)=N'shcn' ORDER BY t.name")
        if($triggers.Count -ne 13 -or @($triggers|Where-Object Disabled).Count){throw 'All 13 original SHCN triggers must be enabled.'}
        foreach($reference in $references){
            if($reference.ParentSchema -cne 'dbo' -or $reference.Parent -notin $projections){continue}
            if($reference.ChildSchema -ceq 'shcn'){continue}
            if($reference.ChildSchema -ceq 'dbo' -and $reference.Child -in $projections){$filter=' AND (c.he_thong_nguon_id IS NULL OR c.he_thong_nguon_id<>1)'}else{$filter=''}
            foreach($identifier in @($reference.ChildSchema,$reference.Child,$reference.ChildColumn,$reference.Parent,$reference.ParentColumn)){Assert-DemoIdentifier $identifier}
            $count=[long](Scalar "SELECT COUNT_BIG(*) n FROM [$($reference.ChildSchema)].[$($reference.Child)] c JOIN dbo.[$($reference.Parent)] p ON c.[$($reference.ChildColumn)]=p.[$($reference.ParentColumn)] WHERE p.he_thong_nguon_id=1 $filter")
            if($count -eq 0){continue}
            $known=$reference.ChildSchema -ceq 'dbo' -and $reference.Child -in @('qua_trinh_cong_tac','phan_quyen_nguoi_dung','van_ban','doi_tuong_nhan_thong_bao','cong_sv_thong_tin_sv')
            if(-not $known){throw "Protected reference from $($reference.ChildSchema).$($reference.Child); no cascade deletion."}
        }
        if([long](Scalar "SELECT COUNT_BIG(*) n FROM dbo.van_ban WHERE don_vi_so_huu_id IN(SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=1) AND ISNULL(ma_phan_he,N'')<>N'SHCN'") -gt 0){throw 'A foreign document uses demo units.'}
        if([long](Scalar "SELECT COUNT_BIG(*) n FROM dbo.phan_quyen_nguoi_dung WHERE don_vi_id IN(SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=1) AND ISNULL(ma_phan_he,N'')<>N'SHCN'") -gt 0){throw 'A foreign grant uses demo units.'}
        $fingerprints=Protected $scope
        if($Mode -in @('plan','status')){
            $plan=[ordered]@{Package='ctsv.shcn.sis-transition';Version='1.0.0';Operation=[guid]::NewGuid().ToString();Target='DEV2022/ctsv_dev';CreatedUtc=[datetime]::UtcNow.ToString('o');Inventory=$inventory;Triggers=$triggers;Protected=$fingerprints;Accounts=$scope.AccountCount}
            if($Mode -eq 'plan'){[void](New-Item -ItemType Directory -Path $folder -Force);$plan|ConvertTo-Json -Depth 12|Set-Content -LiteralPath $planFile -Encoding utf8}
            [ordered]@{Action=$Mode;PlanFile=$planFile;DemoAccounts=$scope.AccountCount;ProjectionRows=($projections|ForEach-Object{$inventory["dbo.$_"].Rows}|Measure-Object -Sum).Sum;ShcnRows=($shcn|ForEach-Object{$inventory["shcn.$_"].Rows}|Measure-Object -Sum).Sum;ProtectedGroups=$fingerprints.Count;DatabaseWritten=$false}|ConvertTo-Json -Compress
            return
        }
        if(@(Get-NetTCPConnection -LocalPort 8443 -State Listen -ErrorAction SilentlyContinue).Count){throw 'Stop the CTSV backend before applying the reviewed plan.'}
        $plan=Get-Content -LiteralPath $planFile -Raw|ConvertFrom-Json -AsHashtable
        if($plan.Package -cne 'ctsv.shcn.sis-transition' -or $plan.Version -cne '1.0.0' -or $plan.Target -cne 'DEV2022/ctsv_dev'){throw 'Unexpected reviewed plan.'}
        Assert-Same $plan.Inventory $inventory 'Reviewed inventory';Assert-Same $plan.Triggers $triggers 'Triggers';Assert-Same $plan.Protected $fingerprints 'Protected data'
        $backupDirectory=[string](Scalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath')) value")
        $backup=Join-Path $backupDirectory ('ctsv_dev_pre_sis_transition_'+[guid]::NewGuid().ToString('N')+'.bak')
        [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 180)
        [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 180)
        $tx=$db.BeginTransaction([Data.IsolationLevel]::Serializable)
        [void](Rows "SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;SET ANSI_PADDING ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;DECLARE @lock int;EXEC @lock=sys.sp_getapplock @Resource=N'shcn.dev.sis-transition.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @lock<0 THROW 51779,'SHCN maintenance lock unavailable',1;")
        foreach($table in @($projections|ForEach-Object{"dbo.$_"})+@($shcn|ForEach-Object{"shcn.$_"})){[void](Rows "SELECT COUNT_BIG(*) n FROM $table WITH(TABLOCKX,HOLDLOCK)")}
        Assert-Target;Assert-Same $plan.Inventory (Inventory $scope) 'Locked inventory';Assert-Same $plan.Protected (Protected $scope) 'Locked protected data'
        $reason='Owner 16/12/2026 chose to discard the old SHCN demo and import the replacement SIS seed; preserve admin, other modules and historical signed files.'
        $accounts=$scope.Accounts;$users=$scope.Users
        [void](Rows @"
DECLARE @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00');
DECLARE @audit TABLE(account_id uniqueidentifier,id bigint);
INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,ThoiDiem,TacNhanHeThong,TaiKhoanDichID,HanhDong,LyDo,PhienBanTokenTruoc,PhienBanTokenSau)
OUTPUT inserted.TaiKhoanDichID,inserted.ID INTO @audit
SELECT NEWID(),@p0,@now,'auth',ID,'ACCOUNT_LINKS_CHANGED',@p1,PhienBanToken,PhienBanToken+1 FROM dbo.TaiKhoan WHERE ID IN($accounts);
UPDATE l SET KetThucLuc=@now,NhatKyKetThucID=a.id FROM dbo.LienKetHoSo l JOIN @audit a ON a.account_id=l.TaiKhoanID WHERE l.KetThucLuc IS NULL AND l.HeThongNguon IN(N'SIS_MOCK',N'DEV-SIS-SYNC');
INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,ThoiDiem,TacNhanHeThong,TaiKhoanDichID,HanhDong,LyDo,VaiTroID)
SELECT NEWID(),@p0,@now,'auth',a.TaiKhoanID,'ACCOUNT_ROLE_REVOKED',@p1,a.VaiTroID FROM dbo.TaiKhoan_VaiTro a JOIN dbo.VaiTro r ON r.ID=a.VaiTroID WHERE a.TaiKhoanID IN($accounts) AND r.MaVaiTro LIKE N'shcn[_]%';
DELETE a FROM dbo.TaiKhoan_VaiTro a JOIN dbo.VaiTro r ON r.ID=a.VaiTroID WHERE a.TaiKhoanID IN($accounts) AND r.MaVaiTro LIKE N'shcn[_]%';
UPDATE dbo.TaiKhoan SET PhienBanToken=PhienBanToken+1,ThoiDiemCapNhat=@now WHERE ID IN($accounts);
DELETE FROM dbo.phan_quyen_nguoi_dung WHERE ma_phan_he=N'SHCN' AND (nguoi_dung_id IN($users) OR don_vi_id IN(SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=1));
UPDATE dbo.van_ban SET don_vi_so_huu_id=NULL WHERE ma_phan_he=N'SHCN' AND don_vi_so_huu_id IN(SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=1);
UPDATE q SET trang_thai=N'cancelled',thoi_diem_huy=@now,ly_do_huy=@p1,thoi_diem_cap_nhat=@now FROM dbo.yeu_cau_ky q JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE v.ma_phan_he=N'SHCN' AND ISNULL(q.trang_thai,N'') NOT IN(N'completed',N'cancelled');
UPDATE dbo.cong_sv_thong_tin_sv SET sinh_vien_nguon_id=NULL WHERE sinh_vien_nguon_id IN(SELECT id FROM dbo.sinh_vien WHERE he_thong_nguon_id=1);
DELETE FROM dbo.nguoi_nhan_thong_bao WHERE thong_bao_id IN(SELECT id FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN');
DELETE FROM dbo.doi_tuong_nhan_thong_bao WHERE thong_bao_id IN(SELECT id FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN');
DELETE FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN';
DELETE FROM dbo.qua_trinh_cong_tac WHERE he_thong_nguon_id=1;
"@ @([guid]$plan.Operation,$reason))
        foreach($trigger in $triggers){Assert-DemoIdentifier $trigger.TriggerName;Assert-DemoIdentifier $trigger.TableName;[void](Rows "DISABLE TRIGGER [shcn].[$($trigger.TriggerName)] ON [shcn].[$($trigger.TableName)]")}
        foreach($table in (Get-DemoDeleteOrder $shcn @($references|Where-Object{$_.ParentSchema -ceq 'shcn' -and $_.ChildSchema -ceq 'shcn'}))){[void](Rows "DELETE FROM shcn.[$table]")}
        foreach($trigger in $triggers){[void](Rows "ENABLE TRIGGER [shcn].[$($trigger.TriggerName)] ON [shcn].[$($trigger.TableName)]")}
        foreach($table in (Get-DemoDeleteOrder $projections @($references|Where-Object{$_.ParentSchema -ceq 'dbo' -and $_.ChildSchema -ceq 'dbo'}))){[void](Rows "DELETE FROM dbo.[$table] WHERE he_thong_nguon_id=1")}
        Assert-Same $plan.Protected (Protected $scope) 'Post-cleanup protected data'
        $afterTriggers=@(Rows "SELECT t.name TriggerName,OBJECT_NAME(t.parent_id) TableName,t.is_disabled Disabled,CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),m.definition)),2) DefinitionHash FROM sys.triggers t JOIN sys.sql_modules m ON m.object_id=t.object_id WHERE OBJECT_SCHEMA_NAME(t.parent_id)=N'shcn' ORDER BY t.name")
        Assert-Same $plan.Triggers $afterTriggers 'Restored triggers'
        foreach($table in $projections){if([long](Scalar "SELECT COUNT_BIG(*) n FROM dbo.[$table] WHERE he_thong_nguon_id=1") -ne 0){throw 'Source projection cleanup incomplete.'}}
        foreach($table in $shcn){if([long](Scalar "SELECT COUNT_BIG(*) n FROM shcn.[$table]") -ne 0){throw 'SHCN cleanup incomplete.'}}
        [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao) VALUES(NEWID(),N'he_thong',N'SHCN_DEMO_RETIRED_FOR_SIS',N'dev_maintenance',N'DEV-SIS-SYNC',@p0,@p1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @([guid]$plan.Operation,$reason))
        $result=[ordered]@{Package=$plan.Package;Version=$plan.Version;Operation=$plan.Operation;AppliedUtc=[datetime]::UtcNow.ToString('o');Backup=$backup;ProjectionRowsRemoved=($projections|ForEach-Object{$inventory["dbo.$_"].Rows}|Measure-Object -Sum).Sum;ShcnRowsRemoved=($shcn|ForEach-Object{$inventory["shcn.$_"].Rows}|Measure-Object -Sum).Sum;DemoAccountLinksRetired=$scope.AccountCount;AccountsDeleted=0;ProtectedGroupsVerified=$fingerprints.Count;CheckpointReset=$false;SchemaChanged=$false}
        $encoded=$result|ConvertTo-Json -Compress
        [void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($ledgerName,$encoded))
        $tx.Commit();$tx.Dispose();$tx=$null
        $result|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $folder 'applied.json') -Encoding utf8
        Write-Output $encoded
    }catch{if($tx){$tx.Rollback()};throw}finally{if($tx){$tx.Dispose()};$db.Dispose();if($locked){$mutex.ReleaseMutex()};$mutex.Dispose()}
}
if($MyInvocation.InvocationName -ne '.') {Invoke-ShcnSisDemoReset $Action}
