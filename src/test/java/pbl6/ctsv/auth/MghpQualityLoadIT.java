package pbl6.ctsv.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Starts the real application on the guarded quality DB. Invoke only #serveLoad. */
class MghpQualityLoadIT extends MghpQualityHttpIT {
    @Test
    @Timeout(value=50,unit=java.util.concurrent.TimeUnit.MINUTES)
    void serveLoad() throws Exception {
        String mode = System.getenv("MGHP_QUALITY_LOAD_MODE");
        assertThat(mode).isIn("baseline-students","baseline-staff","smoke","stress","spike");
        int count = mode.equals("baseline-students")?1:mode.equals("baseline-staff")||mode.equals("smoke")?9:200;
        while (students.size()<count) students.add(actor("sv"+(students.size()+1),null,null,true));
        workingRound = prepareRound();
        var cases = new ArrayList<Map<String,Object>>();
        int[][] distribution = {{14,6,2},{14,6,2},{14,6,2},{13,7,2},{13,7,2},{13,7,2},{13,7,2},{13,6,3},{13,8,3}};
        int index=0;
        for (int policy=0; policy<9; policy++) {
            int[] amounts = count==200?distribution[policy]:new int[]{policy==7?0:1,policy==7?1:0,0};
            for (int kind=0; kind<amounts.length; kind++) {
                for (int number=0; number<amounts[kind]; number++) {
                    if(index>=count) continue;
                    var student = students.get(index);
                    var entry = new LinkedHashMap<String,Object>();
                    entry.put("index",index++);
                    entry.put("username",student.username());
                    entry.put("studentId",student.studentId().toString());
                    entry.put("profile","M"+(policy+1));
                    entry.put("outcome",List.of("complete","supplement","rejected").get(kind));
                    cases.add(entry);
                }
            }
        }
        if (mode.equals("baseline-staff")) {
            for (var entry : cases) {
                int number = ((Number)entry.get("index")).intValue();
                applications.add(register(students.get(number),entry.get("profile").toString(),workingRound));
                entry.put("outcome","complete");
            }
        }
        Path directory = Path.of(System.getenv("MGHP_QUALITY_LOAD_DIR"));
        Files.createDirectories(directory);
        assertThat(Files.exists(directory.resolve("ready.json"))).as("Never reuse a load run directory").isFalse();
        var manifest = new LinkedHashMap<String,Object>();
        manifest.put("mode",mode);
        manifest.put("database","ctsv_mghp_quality_test");
        manifest.put("backendPid",ProcessHandle.current().pid());
        manifest.put("baseUrl","https://127.0.0.1:"+port);
        manifest.put("roundId",Long.toString(workingRound));
        manifest.put("semesterId",Long.toString(semesterId));
        manifest.put("specialist",specialist.username());
        manifest.put("cases",cases);
        manifest.put("common",Map.of("classId",Long.toString(classId),"cohortId",Long.toString(cohortId),
                "ethnicityId",Long.toString(ethnicityId),"unitId",Long.toString(unitId)));
        manifest.put("scopeCode","hoc_phi_chuong_trinh_chinh");
        var policyIds=new LinkedHashMap<String,String>();
        policies.forEach((code,version)->policyIds.put(code,version.path("policyVersionId").asText()));
        manifest.put("policyIds",policyIds);
        manifest.put("profile",prefix);
        manifest.put("cloudinary","REAL");
        manifest.put("ca","NOT_USED");
        int studentVus=mode.equals("stress")?100:mode.equals("spike")?200:mode.equals("baseline-students")?1:9;
        try(var leases=new pbl6.ctsv.mghp.testsupport.QualityWorkloadLeases(PASSWORD,studentVus)) {
        manifest.put("coordinatorUrl",leases.url());
        Files.writeString(directory.resolve("ready.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(manifest));
        Instant deadline=Instant.now().plus(Duration.ofMinutes(45));
        while (!Files.exists(directory.resolve("finished.json"))) {
            if (Instant.now().isAfter(deadline)) throw new IllegalStateException("Quality load exceeded its bounded runtime");
            Thread.sleep(1000);
        }
        var finished=JSON.readTree(Files.readString(directory.resolve("finished.json")));
        assertThat(finished.path("profile").asText()).isEqualTo(prefix);
        assertThat(jdbc.queryForObject("SELECT DB_NAME()",String.class)).isEqualTo("ctsv_mghp_quality_test");
        int registered=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=?",Integer.class,workingRound);
        int rejected=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND trang_thai=N'rejected'",Integer.class,workingRound);
        int confirmed=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_danh_gia_dieu_kien WHERE dot_xet_id=? AND trang_thai_xu_ly=N'confirmed' AND la_ban_hien_hanh=1",Integer.class,workingRound);
        var checks=new LinkedHashMap<String,Object>();
        checks.put("registered",registered);
        checks.put("rejected",rejected);
        checks.put("confirmedHardcopy",confirmed);
        int supplements=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_yeu_cau_bo_sung s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id WHERE h.dot_xet_id=? AND s.trang_thai=N'completed'",Integer.class,workingRound);
        checks.put("completedSupplements",supplements);
        checks.put("sisWithoutProcess",jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND qua_trinh_hoc_id IS NULL AND che_do_nguon=N'sis'",Integer.class,workingRound));
        checks.put("signingRequests",jdbc.queryForObject("SELECT COUNT(*) FROM dbo.yeu_cau_ky",Integer.class));
        checks.put("fileOperations",jdbc.queryForList("SELECT trang_thai AS state,COUNT(*) AS count FROM dbo.luot_tai_tep GROUP BY trang_thai"));
        checks.put("onlineStatuses",jdbc.queryForList("SELECT trang_thai AS state,COUNT(*) AS count FROM dbo.mghp_ho_so WHERE dot_xet_id=? GROUP BY trang_thai",workingRound));
        checks.put("supplementStatuses",jdbc.queryForList("SELECT s.trang_thai AS state,COUNT(*) AS count FROM dbo.mghp_yeu_cau_bo_sung s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id WHERE h.dot_xet_id=? GROUP BY s.trang_thai",workingRound));
        checks.put("lockedCouncilVersions",jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=? AND v.trang_thai=N'locked'",Integer.class,workingRound));
        var violations=new ArrayList<Map<String,Object>>();
        for(String table:jdbc.queryForList("SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID(N'dbo') AND name LIKE N'mghp[_]%'",String.class)) {
            if(!table.matches("mghp_[a-zA-Z0-9_]+")) throw new IllegalStateException("Unexpected quality constraint target");
            violations.addAll(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<List<Map<String,Object>>>)connection->{
                var found=new ArrayList<Map<String,Object>>();
                try(var statement=connection.createStatement()) {
                    boolean hasResult=statement.execute("DBCC CHECKCONSTRAINTS (N'dbo."+table+"') WITH ALL_CONSTRAINTS, NO_INFOMSGS");
                    while(hasResult || statement.getUpdateCount()!=-1) {
                        if(hasResult) try(var rows=statement.getResultSet()) {
                            var metadata=rows.getMetaData();
                            while(rows.next()) {
                                var row=new LinkedHashMap<String,Object>();
                                for(int column=1;column<=metadata.getColumnCount();column++) row.put(metadata.getColumnLabel(column),rows.getObject(column));
                                found.add(row);
                            }
                        }
                        hasResult=statement.getMoreResults();
                    }
                }
                return found;
            }));
        }
        checks.put("constraintViolations",violations);
        Files.writeString(directory.resolve("database-results.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(checks));
        // Preserve assignment and storage evidence even when a subsequent business assertion fails.
        Files.writeString(directory.resolve("vu-assignments.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(leases.snapshot()));
        Files.writeString(directory.resolve("file-ledger.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(
                jdbc.queryForList("SELECT CONVERT(nvarchar(36),id) AS operationId,trang_thai AS state,tep_id AS fileId,ten_cloud AS cloud,ma_cong_khai AS publicId,kich_thuoc AS bytes,sha256 FROM dbo.luot_tai_tep ORDER BY id")));
        assertThat(registered).isEqualTo(count);
        assertThat(checks.get("sisWithoutProcess")).isEqualTo(count);
        assertThat(checks.get("signingRequests")).isEqualTo(0);
        if (!mode.equals("baseline-students")) {
            assertThat(rejected).isEqualTo(count==200?20:0);
            assertThat(confirmed).isEqualTo(count==200?180:9);
            assertThat(supplements).isEqualTo((int)cases.stream().filter(entry->entry.get("outcome").equals("supplement")).count());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=? AND v.trang_thai=N'locked'",Integer.class,workingRound)).isEqualTo(1);
        }
        assertThat((List<?>)checks.get("constraintViolations")).isEmpty();
        }
    }
}
