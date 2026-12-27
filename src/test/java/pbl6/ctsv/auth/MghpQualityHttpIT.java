package pbl6.ctsv.auth;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pbl6.ctsv.foundation.sync.SyncResourceRegistry;
import pbl6.ctsv.mghp.service.signing.SigningProvider;
import pbl6.ctsv.mghp.testsupport.QualityDatabase;
import pbl6.ctsv.mghp.testsupport.QualityPolicyFixture;
import pbl6.ctsv.mghp.validator.intake.OnlineChecklistDefinition;
import pbl6.ctsv.shared.files.PrivateFileStorage;

/** HTTP/TLS/Auth/L1 authorization/JPA/SQL are REAL. Only outbound storage/CA are controlled. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, classes=MghpQualityHttpIT.Config.class,
        properties={"ctsv.auth.enabled=true", "ctsv.auth.bootstrap-enabled=false", "ctsv.foundation.enabled=true",
                "ctsv.mghp.configuration.enabled=true", "ctsv.mghp.applications.enabled=true", "ctsv.files.enabled=true",
                "ctsv.files.reconciliation.enabled=false", "ctsv.mghp.signing.enabled=true",
                "ctsv.mghp.signing.worker.enabled=false", "ctsv.mghp.publication.worker.enabled=false",
                "ctsv.mghp.signing.support.monitor.enabled=false",
                "ctsv.sync.enabled=false", "ctsv.sync.authoritative-source-code=MGHP-QUALITY",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
                "spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.open-in-view=false",
                "spring.jpa.properties.hibernate.hbm2ddl.jdbc_metadata_extraction_strategy=individually",
                "spring.jpa.hibernate.naming.physical-strategy=pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy",
                "server.address=127.0.0.1"})
@ActiveProfiles({"local","test"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MghpQualityHttpIT {
    static final String MANAGER = "/api/ctsv/mghp/quan-ly";
    static final String PERSONAL = "/api/ctsv/mghp/ca-nhan";
    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    static final String PASSWORD = System.getenv().getOrDefault("MGHP_QUALITY_PASSWORD", "Quality!" + UUID.randomUUID());

    @Configuration(proxyBeanMethods=false)
    @EnableAutoConfiguration
    @EntityScan("pbl6.ctsv")
    @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp","pbl6.ctsv.shared"},
            excludeFilters={@ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),
                    @ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
    static class Config {
        @Bean DataSource qualityDataSource() {
            var configuration = new com.zaxxer.hikari.HikariConfig();
            configuration.setDataSource(QualityDatabase.migrate());
            configuration.setPoolName("mghp-quality");
            configuration.setMaximumPoolSize(10);
            return new com.zaxxer.hikari.HikariDataSource(configuration);
        }
        @Bean @ConditionalOnProperty(name="ctsv.files.cloudinary.enabled",havingValue="false",matchIfMissing=true)
        PrivateFileStorage qualityStorage() { return new SigningHttpIT.StorageStub(); }
        @Bean @Primary @ConditionalOnProperty(name="mghp.quality.ca-real",havingValue="false",matchIfMissing=true)
        SigningProvider qualitySigningProvider() { return new SigningHttpIT.ProviderStub(); }
    }

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) throws Exception {
        AuthHttpIT.configuration(registry);
        registry.add("ctsv.files.cloudinary.enabled", () -> Boolean.getBoolean("mghp.quality.storage-real"));
        registry.add("mghp.quality.ca-real", () -> Boolean.getBoolean("mghp.quality.ca-real"));
        registry.add("ca-dut.enabled", () -> Boolean.getBoolean("mghp.quality.ca-real"));
        registry.add("ctsv.mghp.signing.result-spool-dir", () -> Path.of(System.getenv("MGHP_QUALITY_RUN_DIR"),"integration","spool").toString());
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired RequestMappingHandlerMapping mappings;
    @Autowired pbl6.ctsv.mghp.service.signing.SigningWorker signingWorker;
    @Autowired SigningProvider signingProvider;
    @Autowired pbl6.ctsv.shared.files.ManagedFiles managedFiles;
    @Autowired pbl6.ctsv.mghp.service.publication.PublicationWorker publicationWorker;
    @LocalServerPort int port;
    HttpClient transport;
    Actor specialist;
    Actor denied;
    Actor platformAdmin;
    Actor deputy;
    Actor principal;
    final List<Actor> students = new ArrayList<>();
    long sourceId;
    long programId;
    long cohortId;
    long classId;
    long semesterId;
    long unitId;
    long ethnicityId;
    long workingRound;
    final Map<String, JsonNode> policies = new LinkedHashMap<>();
    final List<ApplicationCase> applications = new ArrayList<>();
    final String prefix = "QUALITY-" + UUID.randomUUID().toString().substring(0, 8);
    final List<Map<String,Object>> observations = java.util.Collections.synchronizedList(new ArrayList<>());

    record Actor(long userId, Long studentId, String username, String token, UUID accountId) {}
    record ApplicationCase(Actor actor, String profile, long applicationId, long submissionId,
            com.fasterxml.jackson.databind.node.ObjectNode payload) {}
    record Reply(int status, HttpHeaders headers, String body) {
        JsonNode json() throws Exception { return JSON.readTree(body); }
        String tag() { return headers.firstValue("ETag").orElseThrow(); }
        Reply expect(int expected) {
            String safe = body.replaceAll("(?i)(\\\"(?:accessToken|refreshToken|password)\\\"\\s*:\\s*\\\")[^\\\"]*", "$1[REDACTED]");
            assertThat(status).as(safe).isEqualTo(expected);
            return this;
        }
    }

    Reply call(String method, String path, Object body, Actor actor, String tag) throws Exception {
        String encoded = body == null ? null : JSON.writeValueAsString(body);
        return raw(method, path, encoded, actor == null ? null : actor.token(), tag);
    }

    Reply raw(String method, String path, String body, String token, String tag) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(45));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (tag != null) request.header("If-Match", tag);
        if (body != null) request.header("Content-Type", "application/json");
        if (path.startsWith("/api/xac-thuc/")) request.header("Origin", AuthHttpIT.ORIGIN).header("X-CSRF-Protection", "1");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        var response = transport.send(request.build(), HttpResponse.BodyHandlers.ofString());
        String actorKind;
        if (token == null) actorKind = "anonymous";
        else if (denied != null && token.equals(denied.token())) actorKind = "without_grant";
        else actorKind = "authenticated";
        observations.add(Map.of("method",method,"path",path,"status",response.statusCode(),"actorKind",actorKind));
        return new Reply(response.statusCode(), response.headers(), response.body());
    }

    long id(String sql, Object... arguments) {
        return jdbc.queryForObject(sql + ";SELECT CAST(SCOPE_IDENTITY() AS bigint)", Long.class, arguments);
    }

    @BeforeAll void fixture() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DB_NAME()", String.class)).isEqualTo(QualityDatabase.NAME);
        transport = HttpClient.newBuilder().sslContext(AuthHttpIT.testTls).connectTimeout(Duration.ofSeconds(5)).build();
        var sources = jdbc.queryForList("SELECT id FROM dbo.he_thong_ngoai WHERE ma=N'MGHP-QUALITY'", Long.class);
        sourceId = sources.isEmpty()
                ? id("INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong) VALUES(?,N'Nguồn SIS kiểm thử MGHP',1)", "MGHP-QUALITY")
                : sources.getFirst();
        String epoch = UUID.randomUUID().toString();
        for (String resource : SyncResourceRegistry.allResourceNames()) {
            jdbc.update("IF EXISTS(SELECT 1 FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND tai_nguyen=?) UPDATE dbo.dong_bo_trang_thai SET source_epoch=?,ct_version=1,dang_ghi_do=0,thoi_diem_thanh_cong_cuoi=SYSUTCDATETIME() WHERE he_thong_nguon_id=? AND tai_nguyen=? ELSE INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,the_he,source_epoch,ct_version,dang_ghi_do,thoi_diem_thanh_cong_cuoi) VALUES(?,?,1,?,1,0,SYSUTCDATETIME())", sourceId, resource, epoch, sourceId, resource, sourceId, resource, epoch);
        }
        programId = id("INSERT dbo.chuong_trinh_dao_tao(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,sha256_ban_ghi_nguon) VALUES(?,N'Công nghệ thông tin — dữ liệu kiểm thử',?,?,?)", prefix+"-CT", sourceId, prefix+"-CT", "a".repeat(64));
        cohortId = id("INSERT dbo.khoa_hoc(ma,nam_tuyen_sinh_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai) VALUES(?,N'2024',?,?)", prefix+"-K", sourceId, prefix+"-K");
        classId = id("INSERT dbo.lop_sinh_hoat(ma,ten,chuong_trinh_dao_tao_id,khoa_hoc_id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai) VALUES(?,N'Lớp kiểm thử MGHP',?,?,?,?)", prefix+"-L", programId, cohortId, sourceId, prefix+"-L");
        semesterId = id("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'Học kỳ kiểm thử MGHP',(SELECT COALESCE(MAX(so_thu_tu),9999)+1 FROM dbo.hoc_ky),'20260901','20270131',N'verified',N'Lịch kiểm thử tổng hợp')", prefix+"-HK");
        unitId = id("INSERT dbo.don_vi(ma,ten) VALUES(?,N'Khoa Công nghệ thông tin — kiểm thử')", prefix+"-KHOA");
        ethnicityId = id("INSERT dbo.dan_toc(ten) VALUES(N'Dân tộc trong bộ dữ liệu kiểm thử')");
        specialist = actor("cv", "cv_ctsv", "MGHP", false);
        denied = actor("denied", null, null, false);
        platformAdmin = actor("admin", "admin_ctsv", "CTSV", false);
        deputy = actor("pp", "pho_truong_phong", "MGHP", false);
        principal = actor("pht", "pho_hieu_truong", "MGHP", false);
        for (int number=1; number<=9; number++) students.add(actor("sv"+number, null, null, true));
        System.setProperty("ctsv.mghp.signing.mode","TEST");
        System.setProperty("ctsv.mghp.signing.provider-id",Long.toString(id("INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong) VALUES(?,N'Nhà cung cấp ký trong bộ kiểm thử',1)",prefix+"-CA")));
        String category = UUID.randomUUID().toString();
        if (Boolean.getBoolean("mghp.quality.ca-real")) {
            var client = new pbl6.ctsv.shared.ca.CaDutClient(URI.create(System.getenv("CA_DUT_URL")),System.getenv("CA_DUT_CLIENT_ID"),System.getenv("CA_DUT_CLIENT_SECRET"),java.time.Clock.systemUTC());
            category = client.categories().getFirst().id().toString();
        }
        System.setProperty("ctsv.mghp.signing.category-id",category);
        for (String key : List.of("minutes-first","decision-first","last")) {
            Actor signer = key.equals("minutes-first")?specialist:key.equals("decision-first")?deputy:principal;
            String email = key.equals("last")?"signer-b@example.invalid":"signer-a@example.invalid";
            if (Boolean.getBoolean("mghp.quality.ca-real")) email = System.getenv().getOrDefault(key.equals("last")?"MGHP_QUALITY_LAST_EMAIL":"MGHP_QUALITY_FIRST_EMAIL",key.equals("last")?"staff.c@dut.udn.vn":"officer.e@dut.udn.vn");
            System.setProperty("ctsv.mghp.signing."+key+".user-id",Long.toString(signer.userId()));
            System.setProperty("ctsv.mghp.signing."+key+".email",email);
            System.setProperty("ctsv.mghp.signing."+key+".authority-reference","Ánh xạ người ký TEST cho task kiểm thử được owner duyệt");
        }
    }

    Actor actor(String name, String role, String module, boolean student) throws Exception {
        UUID account = UUID.randomUUID();
        String username = prefix.toLowerCase() + "-" + name;
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,ThoiDiemTao,ThoiDiemCapNhat) VALUES(?,?,?,?,?,?)",
                account.toString(), username, username, new AuthCredentials().hash(PASSWORD), now, now);
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'", account.toString());
        long user = id("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,?,1)", username+"@example.invalid", "Người dùng kiểm thử " + name);
        jdbc.update("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,SYSUTCDATETIME())", user, "https://auth.ctsv.test", account.toString());
        if (role != null) {
            id("INSERT dbo.can_bo(ma_cb,nguoi_dung_id) VALUES(?,?)", username, user);
            jdbc.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,la_grant_chuan,bao_gom_don_vi_con,hieu_luc_tu,nguoi_cap_quyen_id,thoi_diem_tao) SELECT ?,id,?,1,0,DATEADD(day,-1,SYSUTCDATETIME()),?,SYSUTCDATETIME() FROM dbo.vai_tro WHERE ma=?", user, module, user, role);
        }
        Long studentId = null;
        if (student) {
            studentId = id("INSERT dbo.sinh_vien(mssv,ho_ten,ngay_sinh,nguoi_dung_id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,sha256_ban_ghi_nguon,thoi_diem_dong_bo,chuong_trinh_hien_tai_id,khoa_hoc_hien_tai_id,lop_hien_tai_id,trang_thai_hoc_tap_nguon,hoc_ky_ap_dung_nguon_id,ngay_nhap_hoc_nguon) VALUES(?,?,'20060115',?,?,?, ?,SYSUTCDATETIME(),?,?,?,N'DANG_HOC',?,N'2024-09-01')",
                    username, "Sinh viên kiểm thử " + name, user, sourceId, username, "b".repeat(64), programId, cohortId, classId, semesterId);
            jdbc.update("UPDATE dbo.sinh_vien SET dan_toc_id=?,khoa_quan_ly_hien_tai_id=?,gioi_tinh=N'NAM',so_cccd=N'000000000001',so_dien_thoai=N'0900000001' WHERE id=?", ethnicityId, unitId, studentId);
        }
        var login = call("POST", "/api/xac-thuc/dang-nhap", Map.of("username", username, "password", PASSWORD), null, null).expect(200);
        return new Actor(user, studentId, username, login.json().path("accessToken").asText(), account);
    }

    @Test @Order(1) void A01_realHibernateAndDatabaseTargetAreValidated() {
        assertThat(entityManagerFactory.isOpen()).isTrue();
        assertThat(entityManagerFactory.getProperties().get("hibernate.hbm2ddl.auto")).isEqualTo("validate");
        assertThat(jdbc.queryForObject("SELECT DB_NAME()", String.class)).isEqualTo("ctsv_mghp_quality_test");
    }

    @Test @Order(2) void A18_realSecurityChainSeparatesManagerStudentAndPlatformAdmin() throws Exception {
        call("GET", MANAGER+"/chinh-sach", null, null, null).expect(401);
        raw("GET", MANAGER+"/chinh-sach", null, "not-a-token", null).expect(401);
        var list = call("GET", MANAGER+"/chinh-sach", null, specialist, null).expect(200).json();
        assertThat(list.size()).isGreaterThanOrEqualTo(9);
        call("GET", MANAGER+"/chinh-sach", null, students.getFirst(), null).expect(403);
        call("GET", MANAGER+"/chinh-sach", null, denied, null).expect(403);
        call("GET", MANAGER+"/chinh-sach", null, platformAdmin, null).expect(403);
    }

    @Test @Order(3) void A02_unusedPolicyAndItsVersionCanBeCreatedReadAndDeletedThroughHttp() throws Exception {
        String base = MANAGER+"/chinh-sach";
        var created = call("POST", base, Map.of("code", prefix+"-CUSTOM", "name", "Chính sách kiểm thử xóa"), specialist, null).expect(201);
        String path = base+"/"+created.json().path("id").asText();
        assertThat(created.headers().firstValue("Location")).hasValue(path);
        var version = call("POST", path+"/phien-ban", QualityPolicyFixture.policy("M2"), specialist, created.tag()).expect(201);
        String versionPath = path+"/phien-ban/"+version.json().path("version").asInt();
        var read = call("GET", versionPath, null, specialist, null).expect(200);
        assertThat(read.json().path("canDelete").asBoolean()).isTrue();
        read = call("PUT", versionPath, QualityPolicyFixture.policy("M2"), specialist, read.tag()).expect(200);
        call("GET", path + "/phien-ban", null, specialist, null).expect(200);
        read = call("POST", versionPath + "/ngung-su-dung", null, specialist, read.tag()).expect(200);
        call("DELETE", versionPath, null, specialist, read.tag()).expect(204);
        var root = call("GET", path, null, specialist, null).expect(200);
        root = call("POST", path + "/ngung-su-dung", null, specialist, root.tag()).expect(200);
        call("DELETE", path, null, specialist, root.tag()).expect(204);
        call("GET", path, null, specialist, null).expect(404);
    }

    @Test @Order(4) void A18_strictJsonAndPermissionChecksDoNotCreatePolicies() throws Exception {
        long before = jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_chinh_sach", Long.class);
        String path = MANAGER+"/chinh-sach";
        raw("POST", path, "{\"code\":\"A\",\"code\":\"B\",\"name\":\"test\"}", specialist.token(), null).expect(400);
        raw("POST", path, "{\"code\":\"A\",\"name\":\"test\"} {}", specialist.token(), null).expect(400);
        call("POST", path, Map.of("code","A","name","test","ownerId","1"), specialist, null).expect(400);
        call("POST", path, Map.of("code","A","name","test"), denied, null).expect(403);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_chinh_sach", Long.class)).isEqualTo(before);
    }

    @Test @Order(5) void C02_concurrentHttpUpdatesWithOneEtagHaveOneWinner() throws Exception {
        var created = call("POST", MANAGER+"/chinh-sach", Map.of("code",prefix+"-RACE","name","Chính sách kiểm thử đồng thời"), specialist, null).expect(201);
        String path = MANAGER+"/chinh-sach/"+created.json().path("id").asText();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { start.await(); return call("PUT",path,Map.of("code",prefix+"-RACE","name","Tên A"),specialist,created.tag()).status(); });
            var second = pool.submit(() -> { start.await(); return call("PUT",path,Map.of("code",prefix+"-RACE","name","Tên B"),specialist,created.tag()).status(); });
            start.countDown();
            assertThat(List.of(first.get(),second.get())).containsExactlyInAnyOrder(200,412);
        }
        var current = call("GET", path, null, specialist, null).expect(200);
        call("DELETE", path, null, specialist, current.tag()).expect(204);
    }

    @Test @Order(6) void A18_everyRegisteredMghpHttpOperationRejectsAnonymousAndUnprivilegedCallers() throws Exception {
        int checked = 0;
        var manifest = JSON.createArrayNode();
        for (var entry : mappings.getHandlerMethods().entrySet()) {
            if (!entry.getValue().getBeanType().getPackageName().startsWith("pbl6.ctsv.mghp.")) continue;
            for (String template : entry.getKey().getPatternValues()) {
                String path = template.replaceAll("\\{mghpArea:[^}]+}", "quan-ly")
                        .replaceAll("\\{[^}:]+:([^}|]+)(?:\\|[^}]+)?}", "$1")
                        .replaceAll("\\{[^}]+}", "1");
                for (var method : entry.getKey().getMethodsCondition().getMethods()) {
                    var reply = raw(method.name(), path, method.name().equals("GET") ? null : "{}", null, null);
                    var withoutGrant = raw(method.name(), path, method.name().equals("GET") ? null : "{}", denied.token(), null);
                    var endpointEvidence=manifest.addObject().put("method",method.name()).put("template",template)
                            .put("status",reply.status()).put("withoutGrantStatus",withoutGrant.status())
                            .put("handler",entry.getValue().getShortLogMessage());
                    assertThat(reply.status()).as(method+" "+path+" "+reply.body()).isEqualTo(401);
                    assertThat(withoutGrant.status()).as("No L1 grant: " + method + " " + path).isEqualTo(403);
                    if (template.contains("{mghpArea:")) {
                        String personalPath=path.replace("/mghp/quan-ly/","/mghp/ca-nhan/");
                        var personalAnonymous=raw(method.name(),personalPath,method.name().equals("GET")?null:"{}",null,null);
                        var personalWithoutGrant=raw(method.name(),personalPath,method.name().equals("GET")?null:"{}",denied.token(),null);
                        endpointEvidence.put("personalAnonymousStatus",personalAnonymous.status())
                                .put("personalWithoutGrantStatus",personalWithoutGrant.status());
                        assertThat(personalAnonymous.status()).as("Personal anonymous: " + method + " " + personalPath).isEqualTo(401);
                        assertThat(personalWithoutGrant.status()).as("Personal without identity/grant: " + method + " " + personalPath).isEqualTo(403);
                    }
                    checked++;
                }
            }
        }
        assertThat(checked).isGreaterThan(100);
        Path output = Path.of(System.getenv("MGHP_QUALITY_RUN_DIR"), "integration", "anonymous-endpoints-"+prefix+".json");
        Files.createDirectories(output.getParent());
        Files.writeString(output, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(manifest));
    }

    long prepareRound() throws Exception {
        for (int number=1; number<=9; number++) {
            String profile = "M"+number;
            long root = jdbc.queryForObject("SELECT policy_id FROM dbo.mghp_policy_catalog_root WHERE rule_code=?", Long.class, profile);
            String path = MANAGER+"/chinh-sach/"+root;
            var current = call("GET",path,null,specialist,null).expect(200);
            var version = call("POST",path+"/phien-ban",QualityPolicyFixture.policy(profile),specialist,current.tag()).expect(201).json();
            policies.put(profile, version);
        }
        var body = JSON.createObjectNode().put("code",prefix+"-DOT").put("semesterId",Long.toString(semesterId))
                .put("name","Đợt kiểm thử quy trình miễn giảm học phí").putNull("description")
                .put("opensAt",Instant.now().minusSeconds(3600).toString())
                .put("submissionDeadline",Instant.now().plusSeconds(7200).toString())
                .put("reviewDeadline",Instant.now().plusSeconds(10800).toString())
                .put("allowRetroactive",true).put("retroactiveMode","theo_phap_luat")
                .put("midSemesterMode","khoang_ngay_chuyen_vien_xac_nhan");
        var selected = body.putArray("policyVersions");
        int order=0;
        for (var version : policies.values()) selected.addObject().put("policyVersionId",version.path("policyVersionId").asText())
                .putNull("applicationTemplateFileId").put("order",++order);
        var created = call("POST",MANAGER+"/dot-xet",body,specialist,null).expect(201);
        long round = created.json().path("id").asLong();
        call("POST",MANAGER+"/dot-xet/"+round+"/mo",null,specialist,created.tag()).expect(200);
        return round;
    }

    byte[] cachedPdf;
    byte[] samplePdf() throws Exception {
        if(cachedPdf!=null) return cachedPdf;
        String supplied = System.getenv("MGHP_QUALITY_PDF");
        if (supplied != null) return cachedPdf=Files.readAllBytes(Path.of(supplied));
        try (var document = new org.apache.pdfbox.pdmodel.PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            document.save(bytes);
            return cachedPdf=bytes.toByteArray();
        }
    }

    Reply upload(Actor actor, byte[] bytes, String type) throws Exception {
        String boundary = "Quality"+UUID.randomUUID();
        String path = (type.equals("minh-chung") ? PERSONAL : MANAGER)+"/tep/"+type;
        String operation = UUID.randomUUID().toString();
        byte[] start = ("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"kiem-thu.pdf\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] end = ("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(60))
                .header("Authorization","Bearer "+actor.token()).header("Idempotency-Key",operation)
                .header("Content-Type","multipart/form-data; boundary="+boundary)
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(start),
                        HttpRequest.BodyPublishers.ofByteArray(bytes),HttpRequest.BodyPublishers.ofByteArray(end)));
        var response = transport.send(request.build(),HttpResponse.BodyHandlers.ofString());
        observations.add(Map.of("method", "POST", "path", path, "status", response.statusCode()));
        if (response.statusCode() == 200 || response.statusCode() == 201) {
            var receipt = call("GET", (type.equals("minh-chung") ? PERSONAL : MANAGER) + "/tep/luot-tai/" + operation,
                    null, actor, null).expect(200);
            assertThat(receipt.json().path("state").asText()).isEqualTo("ready");
            assertThat(receipt.json().path("file").path("id")).isEqualTo(JSON.readTree(response.body()).path("id"));
        }
        return new Reply(response.statusCode(),response.headers(),response.body());
    }

    ApplicationCase register(Actor actor, String profile, long round) throws Exception {
        var context = call("GET",PERSONAL+"/toi/ngu-canh-ke-khai?dot_xet_id="+round,null,actor,null).expect(200).json();
        long physical = policies.get(profile).path("policyVersionId").asLong();
        JsonNode policy = null;
        for (var candidate : context.path("policyVersions")) {
            if (candidate.path("id").asLong() == physical) policy = candidate;
        }
        assertThat(policy).as("The student's form-context must contain the selected policy").isNotNull();
        var body = JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("roundId",Long.toString(round))
                .put("sourceReference",context.path("sourceReference").asText()).put("policyVersionId",Long.toString(physical));
        var claims = body.putObject("claims");
        claims.put("fullName","Sinh viên kiểm thử "+actor.username().substring(actor.username().lastIndexOf('-')+1))
                .put("citizenId","000000000001").put("birthDate","2006-01-15").put("birthPlace","Đà Nẵng")
                .put("gender","NAM").put("ethnicityId",Long.toString(ethnicityId)).put("classId",Long.toString(classId))
                .put("studentCode",actor.username()).put("cohortId",Long.toString(cohortId))
                .put("managementUnitId",Long.toString(unitId)).put("permanentAddress","Địa chỉ trong bộ dữ liệu kiểm thử")
                .put("phoneNumber","0900000001");
        body.putArray("requestedSemesterIds").add(Long.toString(semesterId));
        body.putObject("statements").put("firstDegree",true).put("alreadyBenefitedAtSameLevel",false)
                .put("salariedWhileStudying",false).put("declarationConfirmed",true);
        body.putArray("relatedPeople").addObject().put("relation","cha").put("fullName","Người cha kiểm thử")
                .put("citizenId","000000000002").put("ethnicityId",Long.toString(ethnicityId))
                .put("permanentAddress","Địa chỉ trong bộ dữ liệu kiểm thử").put("localityCode","TEST")
                .put("workplaceUnitId",Long.toString(unitId)).put("workplaceName","Đơn vị kiểm thử")
                .put("workplaceGroup","DUT").put("employmentStatus",profile.equals("M9")?"da_nghi_huu":"dang_cong_tac")
                .put("statusFrom","2020-01-01").putNull("statusUntil").putNull("matchingStaffCode");
        var documents = body.putArray("documents");
        byte[] pdf = samplePdf();
        for (var group : policy.path("documentGroups")) {
            for (var paper : group.path("documents")) {
                var file = upload(actor,pdf,"minh-chung").expect(201).json();
                var submitted = documents.addObject().put("requirementId",paper.path("id").asText())
                        .put("fileId",file.path("id").asText()).put("documentNumber","KT-"+profile)
                        .put("issuer","Cơ quan trong bộ kiểm thử").putNull("issuedOn").putNull("expiresOn");
                if (paper.path("evidenceSubject").asText().equals("sinh_vien")) submitted.putNull("relatedPersonIndex");
                else submitted.put("relatedPersonIndex",0);
            }
        }
        var created = call("POST",PERSONAL+"/ho-so",body,actor,null).expect(201);
        String location = created.headers().firstValue("Location").orElseThrow();
        String[] parts = location.split("/");
        return new ApplicationCase(actor,profile,Long.parseLong(parts[parts.length-3]),Long.parseLong(parts[parts.length-1]),body);
    }

    @Test @Order(7) void A03_A04_allNineProfilesSubmitThroughRealHttpWithoutAStudyProcess() throws Exception {
        workingRound = prepareRound();
        for (int index=0; index<9; index++) applications.add(register(students.get(index),"M"+(index+1),workingRound));
        assertThat(applications).hasSize(9);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND qua_trinh_hoc_id IS NULL AND che_do_nguon=N'sis'",Integer.class,workingRound)).isEqualTo(9);
    }

    @Test @Order(8) void A05_replayDoesNotCreateANewSubmissionAndForeignStudentCannotReadIt() throws Exception {
        var application = applications.getFirst();
        call("POST",PERSONAL+"/ho-so",application.payload(),application.actor(),null).expect(200);
        var changed = application.payload().deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)changed.path("claims")).put("phoneNumber","0900000002");
        call("POST",PERSONAL+"/ho-so",changed,application.actor(),null).expect(409);
        call("GET",PERSONAL+"/ho-so/"+application.applicationId(),null,students.get(1),null).expect(404);
        call("POST",PERSONAL+"/ho-so/"+application.applicationId()+"/ban-nop",
                application.payload().deepCopy().put("operationId",UUID.randomUUID().toString()),application.actor(),null).expect(410);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,application.applicationId())).isEqualTo(1);
    }

    Reply application(ApplicationCase application) throws Exception {
        return call("GET", MANAGER+"/ho-so/"+application.applicationId(), null, specialist, null).expect(200);
    }

    JsonNode review(ApplicationCase application) throws Exception {
        return call("GET",MANAGER+"/ho-so/"+application.applicationId()+"/ngu-canh-xet-duyet",null,specialist,null).expect(200).json();
    }

    @Test @Order(9) void A06_initialSupplementRequiresAFullSnapshotHasOneResponseAndRequiresStaffReview() throws Exception {
        var original = applications.get(1);
        String rootPath = MANAGER+"/ho-so/"+original.applicationId();
        var created = call("POST",rootPath+"/yeu-cau-bo-sung",Map.of("reason","Cần bổ sung giấy rõ nội dung",
                "deadline",Instant.now().plusSeconds(3600).toString()),specialist,application(original).tag()).expect(201);
        String requestPath = "/yeu-cau-bo-sung/"+created.json().path("id").asText();
        call("PUT",MANAGER+requestPath+"/han-nop",Map.of("deadline",Instant.now().plusSeconds(5400).toString(),
                "reason","Gia hạn trước khi sinh viên phản hồi"),specialist,created.tag()).expect(200);
        call("GET",PERSONAL+requestPath,null,students.get(2),null).expect(404);
        call("POST",rootPath+"/ket-luan",Map.of("result","approved"),specialist,application(original).tag()).expect(409);
        var responseContext = call("GET",PERSONAL+requestPath+"/phan-hoi",null,original.actor(),null).expect(200);
        var response = original.payload().deepCopy().put("operationId",UUID.randomUUID().toString());
        var papers = response.putArray("documents");
        var firstPaper = original.payload().path("documents").get(0).deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)firstPaper).put("fileId",upload(original.actor(),samplePdf(),"minh-chung").expect(201).json().path("id").asText());
        papers.add(firstPaper);
        // BS03 is a complete initial-dossier snapshot (contract §2/§3), unlike the EL partial response.
        call("POST",PERSONAL+requestPath+"/phan-hoi",response,original.actor(),responseContext.tag()).expect(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,original.applicationId())).isEqualTo(1);
        var cancelled=call("POST",MANAGER+requestPath+"/huy",Map.of("reason","Hủy nội dung yêu cầu để phát hành yêu cầu chính xác hơn"),
                specialist,call("GET",MANAGER+requestPath,null,specialist,null).expect(200).tag()).expect(200);
        assertThat(cancelled.json().path("status").asText()).isEqualTo("cancelled");
        var replacement=call("POST",rootPath+"/yeu-cau-bo-sung",Map.of("reason","Cung cấp lại đầy đủ bộ giấy rõ nội dung",
                "deadline",Instant.now().plusSeconds(5400).toString()),specialist,application(original).tag()).expect(201);
        String secondPath = "/yeu-cau-bo-sung/"+replacement.json().path("id").asText();
        var full = original.payload().deepCopy().put("operationId",UUID.randomUUID().toString());
        var fullPapers = full.putArray("documents");
        for (var paper : original.payload().path("documents")) {
            var copy = (com.fasterxml.jackson.databind.node.ObjectNode)paper.deepCopy();
            copy.put("fileId",upload(original.actor(),samplePdf(),"minh-chung").expect(201).json().path("id").asText());
            fullPapers.add(copy);
        }
        var fullContext = call("GET",PERSONAL+secondPath+"/phan-hoi",null,original.actor(),null).expect(200);
        var completed = call("POST",PERSONAL+secondPath+"/phan-hoi",full,original.actor(),fullContext.tag()).expect(201);
        call("POST",PERSONAL+secondPath+"/phan-hoi",full,original.actor(),fullContext.tag()).expect(200);
        call("POST",PERSONAL+secondPath+"/phan-hoi",full.deepCopy().put("operationId",UUID.randomUUID().toString()),
                original.actor(),call("GET",PERSONAL+secondPath+"/phan-hoi",null,original.actor(),null).expect(200).tag()).expect(409);
        var request = call("GET",MANAGER+secondPath,null,specialist,null).expect(200);
        assertThat(request.json().path("status").asText()).isEqualTo("responded");
        call("POST",MANAGER+secondPath+"/hoan-tat",Map.of("reason","Chưa kiểm nội dung"),specialist,request.tag()).expect(409);
        for (var item : request.json().path("items")) {
            call("PUT",MANAGER+"/muc-bo-sung/"+item.path("id").asText()+"/danh-gia",
                    JSON.createObjectNode().putNull("responseDocumentId").put("result","satisfied").put("reason","Đã xem giấy bổ sung"),
                    specialist,request.tag()).expect(200);
            request = call("GET",MANAGER+secondPath,null,specialist,null).expect(200);
        }
        call("POST",MANAGER+secondPath+"/hoan-tat",Map.of("reason","Đã đối chiếu bộ giấy bổ sung"),specialist,request.tag()).expect(200);
        long submission = completed.json().path("submissionId").asLong();
        if (submission == 0) {
            String location = completed.headers().firstValue("Location").orElseThrow();
            submission = Long.parseLong(location.substring(location.lastIndexOf('/')+1));
        }
        applications.set(1,new ApplicationCase(original.actor(),original.profile(),original.applicationId(),submission,full));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?",Integer.class,original.applicationId())).isEqualTo(2);
    }

    void approveOnline(ApplicationCase application) throws Exception {
        String path = MANAGER+"/ho-so/"+application.applicationId();
        var context = review(application);
        for (var document : context.path("documents")) {
            if (document.path("submissionId").asLong() != application.submissionId()) continue;
            call("POST",MANAGER+"/giay-to-da-nop/"+document.path("id").asText()+"/kiem-tra",
                    JSON.createObjectNode().put("kind","content").put("result","pass").putNull("note").putNull("replacesCheckId"),
                    specialist,application(application).tag()).expect(201);
        }
        var checklist = JSON.createObjectNode().put("submissionId",Long.toString(application.submissionId()))
                .put("policyVersionId",policies.get(application.profile()).path("policyVersionId").asText())
                .put("definitionVersion",OnlineChecklistDefinition.VERSION);
        var checked = checklist.putArray("checkedKeys");
        OnlineChecklistDefinition.items(application.profile()).forEach(item -> checked.add(item.key()));
        call("PUT",path+"/dieu-kien-online",checklist,specialist,application(application).tag()).expect(200);
        call("POST",path+"/ket-luan",Map.of("result","approved"),specialist,application(application).tag()).expect(200);
    }

    @Test @Order(10) void A07_onlineApprovalRequiresChecksAndApprovedChecklistForEveryProfile() throws Exception {
        var first = applications.getFirst();
        call("POST",MANAGER+"/ho-so/"+first.applicationId()+"/ket-luan",Map.of("result","approved"),specialist,application(first).tag()).expect(409);
        String paper=review(first).path("documents").get(0).path("id").asText();
        call("POST",MANAGER+"/giay-to-da-nop/"+paper+"/xac-nhan-ban-cung",
                JSON.createObjectNode().put("received",true).putNull("note"),specialist,application(first).tag()).expect(409);
        for (var application : applications) approveOnline(application);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=? AND trang_thai=N'approved'",Integer.class,workingRound)).isEqualTo(9);
    }

    @Test @Order(11) void A08_rejectionAndWithdrawalRetainHistoryAndBlockFurtherSubmission() throws Exception {
        var rejected = register(actor("reject",null,null,true),"M2",workingRound);
        String rejectedPath = MANAGER+"/ho-so/"+rejected.applicationId();
        call("POST",rejectedPath+"/ket-luan",Map.of("result","rejected"),specialist,application(rejected).tag()).expect(400);
        call("POST",rejectedPath+"/ket-luan",Map.of("result","rejected","reason","Giấy không chứng minh đúng đối tượng"),specialist,application(rejected).tag()).expect(200);
        call("POST",rejectedPath+"/yeu-cau-bo-sung",Map.of("reason","Không được mở lại hồ sơ từ chối","deadline",Instant.now().plusSeconds(3600).toString()),specialist,application(rejected).tag()).expect(409);
        var withdrawn = register(actor("withdraw",null,null,true),"M3",workingRound);
        String personalPath = PERSONAL+"/ho-so/"+withdrawn.applicationId();
        call("POST",personalPath+"/rut",Map.of("reason","Sinh viên tự rút"),withdrawn.actor(),call("GET",personalPath,null,withdrawn.actor(),null).expect(200).tag()).expect(200);
        assertThat(application(withdrawn).json().path("status").asText()).isEqualTo("withdrawn");
    }

    @Test @Order(12) void A09_onlineSealIsScopedToTheWholeRoundAndPreservesExcludedApplications() throws Exception {
        String path = MANAGER+"/dot-xet/"+workingRound+"/chot-ho-so-online";
        var preflight = call("GET",path+"?semesterId="+semesterId,null,specialist,null).expect(200);
        call("POST",path,Map.of("semesterId",Long.toString(semesterId),"reason","Đã xử lý toàn bộ hồ sơ"),specialist,preflight.tag()).expect(200);
        call("POST",PERSONAL+"/ho-so",applications.getFirst().payload().deepCopy().put("operationId",UUID.randomUUID().toString()),applications.getFirst().actor(),null).expect(409);
    }

    Reply evaluate(ApplicationCase application, boolean periods) throws Exception {
        var body = JSON.createObjectNode().put("applicationId",Long.toString(application.applicationId()))
                .put("submissionId",Long.toString(application.submissionId())).putNull("benefitId").putNull("updateSubmissionId")
                .putNull("processId").put("semesterId",Long.toString(semesterId))
                .put("policyVersionId",policies.get(application.profile()).path("policyVersionId").asText())
                .put("scopeCode","hoc_phi_chuong_trinh_chinh").put("result","dat").putNull("reason")
                .put("timeEvidence",periods?"Khoảng hưởng đã xác minh trong học kỳ":null)
                .put("ageReferenceDate","2026-09-01").put("birthDateUsed","2006-01-15").putNull("statusHistoryId")
                .putNull("trainingResolution");
        body.putArray("criteria");
        var evidence = body.putArray("evidence");
        for (var document : review(application).path("documents")) {
            if (document.path("submissionId").asLong() == application.submissionId())
                evidence.addObject().put("documentId",document.path("id").asText()).putNull("criterionId")
                        .putNull("from").putNull("to").put("result","dat").putNull("reason");
        }
        var eligible = body.putArray("eligiblePeriods");
        if (periods) eligible.addObject().put("from","2026-09-01").put("to","2027-01-31").put("evidence","Đã kiểm đủ yêu cầu theo kỳ");
        return call("POST",MANAGER+"/danh-gia",body,specialist,null).expect(201);
    }

    @Test @Order(13) void A10_hardCopyAllowsUndatedPapersAndPendingBenefitDatesButSealStillRequiresDates() throws Exception {
        var first=applications.getFirst();
        String paper=review(first).path("documents").get(0).path("id").asText();
        call("POST",MANAGER+"/giay-to-da-nop/"+paper+"/xac-nhan-ban-cung",
                JSON.createObjectNode().put("received",true).putNull("note"),specialist,application(first).tag()).expect(201);
        for (int index=0; index<applications.size(); index++) {
            var evaluation = evaluate(applications.get(index),index!=0);
            String path = MANAGER+"/danh-gia/"+evaluation.json().path("id").asText();
            call("POST",path+"/xac-nhan",Map.of("reason","Đã kiểm bản cứng"),specialist,evaluation.tag()).expect(200);
            if (index==0) pendingEvaluation = path;
        }
        String path = MANAGER+"/dot-xet/"+workingRound+"/dong-xet";
        var preflight = call("GET",path+"?semesterId="+semesterId,null,specialist,null).expect(200);
        call("POST",path,Map.of("semesterId",Long.toString(semesterId),"reason","Chưa có thời gian hưởng của một hồ sơ"),specialist,preflight.tag()).expect(409);
        var current = call("GET",pendingEvaluation,null,specialist,null).expect(200);
        var next = call("POST",pendingEvaluation+"/phien-ban",Map.of("reason","Bổ sung ngày hưởng đã xác minh"),specialist,current.tag()).expect(201);
        String nextPath = MANAGER+"/danh-gia/"+next.json().path("id").asText();
        var body = JSON.createObjectNode();
        for (String field : pbl6.ctsv.mghp.service.evaluation.EvaluationService.FIELDS) body.set(field,next.json().get(field));
        body.put("timeEvidence","Đã xác định thời gian hưởng trong học kỳ");
        body.putArray("eligiblePeriods").addObject().put("from","2026-09-01").put("to","2027-01-31").put("evidence","Xác minh bổ sung ngày hưởng");
        var updated = call("PUT",nextPath,body,specialist,next.tag()).expect(200);
        call("POST",nextPath+"/xac-nhan",Map.of("reason","Hoàn thành thông tin"),specialist,call("GET",nextPath,null,specialist,null).expect(200).tag()).expect(200);
    }

    String pendingEvaluation;
    String decisionPath;
    @Test @Order(14) void A11_A12_immutableSourceFeedsCouncilAndLockHasAnIdempotentReplay() throws Exception {
        String sealPath = MANAGER+"/dot-xet/"+workingRound+"/dong-xet";
        var preflight = call("GET",sealPath+"?semesterId="+semesterId,null,specialist,null).expect(200);
        call("POST",sealPath,Map.of("semesterId",Long.toString(semesterId),"reason","Nguồn đủ căn cứ"),specialist,preflight.tag()).expect(200);
        var body = JSON.createObjectNode().put("roundId",Long.toString(workingRound)).put("code",prefix+"-QD")
                .put("type","initial").putNull("number").putNull("date").putNull("issuingUnitId");
        var decision = call("POST",MANAGER+"/quyet-dinh",body,specialist,null).expect(201);
        decisionPath = MANAGER+"/phien-ban-quyet-dinh/"+decision.json().path("id").asText();
        assertThat(decision.json().path("lines").path("items").size()).isEqualTo(9);
        call("POST",decisionPath+"/xac-nhan",Map.of("reason","Chưa ghi cuộc họp"),specialist,decision.tag()).expect(409);
        var meeting = JSON.createObjectNode().put("minutesCode",prefix+"-BB").putNull("reference")
                .put("meetingAt",Instant.now().minusSeconds(30).toString()).put("place","Phòng họp trong bộ kiểm thử")
                .put("reason","Hội đồng thống nhất 9 hồ sơ");
        var recorded = call("POST",decisionPath+"/ket-luan-hop",meeting,specialist,decision.tag()).expect(201);
        decisionPath = MANAGER+"/phien-ban-quyet-dinh/"+recorded.json().path("id").asText();
        var locked = call("POST",decisionPath+"/xac-nhan",Map.of("reason","Chốt danh sách Hội đồng"),specialist,recorded.tag()).expect(200);
        assertThat(locked.json().path("status").asText()).isEqualTo("locked");
        assertThatThrownBy(() -> jdbc.update("UPDATE dbo.mghp_ung_vien_phien_ban_qd SET ly_do=N'Không được ghi đè nguồn đã chốt' WHERE phien_ban_qd_id=?",
                recorded.json().path("id").asLong())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(call("GET",decisionPath,null,specialist,null).expect(200).json().path("datasetSha256")).isEqualTo(locked.json().path("datasetSha256"));
        call("POST",decisionPath+"/xac-nhan",Map.of("reason","Gửi lại sau khi đã chốt"),specialist,locked.tag()).expect(200);
        call("POST",decisionPath+"/ket-luan-hop",meeting,specialist,locked.tag()).expect(409);
    }

    String minutesDocument;
    String decisionDocument;
    @Test @Order(15) void A13_documentsAreBoundToLockedSourcesAndSigningIsAssignedToEachActor() throws Exception {
        var decision = call("GET",decisionPath,null,specialist,null).expect(200);
        var minutes = decision.json().path("minutes");
        String file = upload(specialist,samplePdf(),"van-ban").expect(201).json().path("id").asText();
        var minutesPdf = call("POST",MANAGER+"/bien-ban/"+minutes.path("id").asText()+"/van-ban",
                Map.of("fileId",file,"title","Biên bản Hội đồng — kiểm thử","evidence","Bộ văn bản kiểm thử"),specialist,minutes.path("etag").asText()).expect(201);
        minutesDocument = MANAGER+"/phien-ban-van-ban/"+minutesPdf.json().path("id").asText();
        var nextDecision = call("GET",decisionPath,null,specialist,null).expect(200);
        String decisionFile = upload(specialist,samplePdf(),"van-ban").expect(201).json().path("id").asText();
        var decisionPdf = call("POST",decisionPath+"/van-ban",Map.of("fileId",decisionFile,"title","Quyết định MGHP — kiểm thử","evidence","Khớp dữ liệu Hội đồng"),specialist,nextDecision.tag()).expect(201);
        decisionDocument = MANAGER+"/phien-ban-van-ban/"+decisionPdf.json().path("id").asText();
        call("POST",decisionDocument+"/yeu-cau-ky",Map.of(),specialist,null).expect(409);
        call("GET",minutesDocument,null,students.getFirst(),null).expect(403);
        call("GET",MANAGER+"/tai-lieu-ky?roundId="+workingRound,null,specialist,null).expect(200);
        var preparation = call("POST",minutesDocument+"/yeu-cau-ky",Map.of(),specialist,null).expect(201);
        minutesRequest = MANAGER+"/yeu-cau-ky/"+preparation.json().path("id").asText();
        var firstStep=preparation.json().path("steps").get(0);
        String authorities=MANAGER+"/buoc-ky/"+firstStep.path("id").asText()+"/can-cu-gui-ky";
        var authorityList=call("GET",authorities,null,specialist,null).expect(200);
        var authorityBody=JSON.createObjectNode().put("type","send_for_selected_signer")
                .put("authorizedSignerEmail",firstStep.path("signerEmail").asText()).putNull("evidenceFileId")
                .put("evidenceReference","Căn cứ kiểm thử, không cho người khác ký thay")
                .put("effectiveAt",Instant.now().minusSeconds(60).toString()).putNull("expiresAt");
        var authority=call("POST",authorities,authorityBody,specialist,authorityList.tag()).expect(201);
        var revoked=call("POST",MANAGER+"/can-cu-gui-ky/"+authority.json().path("id").asText()+"/thu-hoi",
                Map.of("reason","Kết thúc ca kiểm căn cứ gửi ký"),specialist,authority.tag()).expect(200);
        assertThat(revoked.json().path("status").asText()).isEqualTo("revoked");
        assertThat(revoked.json().path("revokedAt").isNull()).isFalse();
        call("GET",minutesRequest,null,deputy,null).expect(404);
        call("POST",minutesRequest+"/gui-ky",signBody(false),deputy,call("GET",minutesRequest,null,specialist,null).expect(200).tag()).expect(404);
    }

    String minutesRequest;
    Object signBody(boolean reviewed) {
        return Map.of("geometry",Map.of("page",1,"x",40,"y",60,"width",150,"height",45),"confirmReviewed",reviewed);
    }

    Reply sign(String request, Actor actor, boolean reviewed, int expectedSignatures) throws Exception {
        var current = call("GET",request,null,actor,null).expect(200);
        Path journal = Path.of(System.getenv("MGHP_QUALITY_RUN_DIR"),"integration","sign-intents-"+prefix+".jsonl");
        Files.createDirectories(journal.getParent());
        Files.writeString(journal,JSON.writeValueAsString(Map.of("state","INTENT","request",request,"actorId",actor.userId(),"realCA",Boolean.getBoolean("mghp.quality.ca-real")))+"\n",java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
        call("POST",request+"/gui-ky",signBody(reviewed),actor,current.tag()).expect(202);
        long requestId = Long.parseLong(request.substring(request.lastIndexOf('/')+1));
        assertThat(signingWorker.runRequest(requestId)).isTrue();
        var result = call("GET",request,null,actor,null).expect(200);
        String state = expectedSignatures==1?"waiting_next":"completed";
        assertThat(result.json().path("status").asText()).as("Inspect intent/SQL/provider receipt before retrying any signature").isEqualTo(state);
        var output = result.json().path("steps").get(expectedSignatures-1).path("outputFile");
        long fileId = output.path("id").asLong();
        var stored = managedFiles.read(fileId);
        var verified = pbl6.ctsv.shared.ca.CaPdfSignatureVerifier.verify(stored.bytes());
        assertThat(verified.cryptoVerified()).isTrue();
        assertThat(verified.signatures()).hasSize(expectedSignatures);
        Files.writeString(journal,JSON.writeValueAsString(Map.of("state","OUTPUT_STORED","request",request,"fileId",fileId,"sha256",stored.sha256(),"signatureCount",expectedSignatures))+"\n",java.nio.file.StandardOpenOption.APPEND);
        return result;
    }

    @Test @Order(16) void A14_eachOfFourSigningStepsStoresItsOwnVerifiedPdf() throws Exception {
        sign(minutesRequest,specialist,false,1);
        sign(minutesRequest,principal,false,2);
        var prepared = call("POST",decisionDocument+"/yeu-cau-ky",Map.of(),specialist,null).expect(201);
        String request = MANAGER+"/yeu-cau-ky/"+prepared.json().path("id").asText();
        sign(request,deputy,true,1);
        sign(request,principal,false,2);
    }

    @Test @Order(17) void A15_publicationIsAtomicIdempotentAndProjectsResultsBeforeTheRoundCompletes() throws Exception {
        String path = decisionPath+"/cong-bo";
        var context = call("GET",path,null,specialist,null).expect(200);
        assertThat(context.json().path("canPublish").asBoolean()).isTrue();
        var command = Map.of("code",prefix+"-CB","publicNote","Kết quả trong bộ kiểm thử MGHP");
        call("POST",path,command,specialist,context.tag()).expect(201);
        var current = call("GET",path,null,specialist,null).expect(200);
        call("POST",path,command,specialist,current.tag()).expect(200);
        publicationWorker.tick();
        var round = call("GET",MANAGER+"/dot-xet/"+workingRound,null,specialist,null).expect(200);
        assertThat(round.json().path("status").asText()).isEqualTo("completed");
        var results = call("GET",MANAGER+"/ket-qua-cong-bo?semesterId="+semesterId+"&roundId="+workingRound,null,specialist,null).expect(200);
        assertThat(results.json().path("totalElements").asInt()).isEqualTo(9);
        for (var application : applications) {
            call("GET",PERSONAL+"/ho-so/"+application.applicationId(),null,application.actor(),null).expect(200);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_quyen_huong WHERE sinh_vien_id=?",Integer.class,application.actor().studentId())).isEqualTo(1);
        }
    }

    @Test @Order(18) void C03_auditFailureRollsBackPolicyAndItsRowversion() throws Exception {
        var created=call("POST",MANAGER+"/chinh-sach",Map.of("code",prefix+"-ATOMIC","name","Chính sách kiểm rollback"),specialist,null).expect(201);
        String path=MANAGER+"/chinh-sach/"+created.json().path("id").asText();
        String trigger="tr_mghp_quality_audit_fault";
        jdbc.execute("CREATE TRIGGER dbo."+trigger+" ON dbo.nhat_ky_thao_tac AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE hanh_dong=N'POLICY_ROOT_UPDATE') THROW 51939,N'QUALITY controlled audit failure',1; END");
        try {
            call("PUT",path,Map.of("code",prefix+"-ATOMIC","name","Tên không được lưu dở"),specialist,created.tag()).expect(500);
            var current=call("GET",path,null,specialist,null).expect(200);
            assertThat(current.json().path("name").asText()).isEqualTo("Chính sách kiểm rollback");
            assertThat(current.tag()).isEqualTo(created.tag());
        }
        finally { jdbc.execute("DROP TRIGGER dbo."+trigger); }
        call("DELETE",path,null,specialist,created.tag()).expect(204);
    }

    @Test @Order(19) void A16_reportsArchiveStudentPortalAndExcelRetainThePublishedDataset() throws Exception {
        for (String path : List.of("/bo-loc-dot-xet","/dot-xet","/dot-xet/"+workingRound+"/lich-trinh/lich-su","/dot-xet/"+workingRound+"/luu-tru",
                "/dot-xet/"+workingRound+"/luu-tru/ho-so","/dot-xet/"+workingRound+"/luu-tru/lich-su",
                "/dot-xet/"+workingRound+"/luu-tru/ho-so/"+applications.getFirst().applicationId(),
                "/bao-cao/danh-sach-ho-so/tuy-chon","/minh-chung/tuy-chon","/minh-chung/nghia-vu","/minh-chung/yeu-cau"))
            call("GET",MANAGER+path,null,specialist,null).expect(200);
        call("GET",MANAGER+"/quyet-dinh?roundId="+workingRound,null,specialist,null).expect(200);
        call("GET",MANAGER+"/cong-bo/quyet-dinh?semesterId="+semesterId+"&roundId="+workingRound,null,specialist,null).expect(200);
        call("GET",minutesDocument,null,specialist,null).expect(200);
        call("GET",decisionDocument,null,specialist,null).expect(200);
        String physicalPolicy=MANAGER+"/phien-ban-chinh-sach/"+policies.get("M1").path("policyVersionId").asText();
        call("GET",physicalPolicy,null,specialist,null).expect(200);
        call("PUT",physicalPolicy,QualityPolicyFixture.policy("M1"),specialist,null).expect(410);
        call("POST",physicalPolicy+"/xac-nhan",Map.of("evidence","Luồng cũ đã nghỉ"),specialist,null).expect(410);
        var locked=call("GET",decisionPath,null,specialist,null).expect(200);
        long usedPolicy=jdbc.queryForObject("SELECT chinh_sach_id FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",Long.class,
                policies.get("M1").path("policyVersionId").asLong());
        String usedPolicyPath=MANAGER+"/chinh-sach/"+usedPolicy;
        var policyRoot=call("GET",usedPolicyPath,null,specialist,null).expect(200);
        call("DELETE",usedPolicyPath,null,specialist,policyRoot.tag()).expect(409);
        String usedVersionPath=usedPolicyPath+"/phien-ban/"+policies.get("M1").path("version").asInt();
        var policyVersion=call("GET",usedVersionPath,null,specialist,null).expect(200);
        call("DELETE",usedVersionPath,null,specialist,policyVersion.tag()).expect(409);
        String decisionId=locked.json().path("decisionId").asText();
        for(String path:List.of("/quyet-dinh/"+decisionId,"/quyet-dinh/"+decisionId+"/lich-su")) call("GET",MANAGER+path,null,specialist,null).expect(200);
        call("GET",decisionPath+"/ung-vien",null,specialist,null).expect(200);
        call("GET",decisionPath+"/dong",null,specialist,null).expect(200);
        String filter="?view=operations&roundId="+workingRound+"&semesterId="+semesterId;
        var summary=call("GET",MANAGER+"/bao-cao/tong-quan"+filter,null,specialist,null).expect(200);
        call("GET",MANAGER+"/bao-cao/ho-so"+filter+"&expectedDataHash="+"0".repeat(64),null,specialist,null).expect(409);
        call("GET",MANAGER+"/bao-cao/ho-so"+filter+"&expectedDataHash="+summary.json().path("dataHash").asText(),null,specialist,null).expect(200);
        String export=MANAGER+"/bao-cao/danh-sach-ho-so?semesterIds="+semesterId+"&roundIds="+workingRound;
        var listing=call("GET",export,null,specialist,null).expect(200);
        assertThat(listing.json().path("totalElements").asInt()).isEqualTo(11);
        byte[] excel=binary(export+"&expectedDataHash="+listing.json().path("dataHash").asText(),"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",specialist);
        try(var workbook=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(excel))) {
            assertThat(workbook.getSheetAt(0).getPhysicalNumberOfRows()).isGreaterThanOrEqualTo(12);
        }
        var student=applications.getFirst().actor();
        for (String path : List.of("/toi/quyen-huong","/toi/minh-chung","/toi/thong-bao","/cong-sinh-vien/thong-tin","/cong-sinh-vien/ket-qua-mghp"))
            call("GET",PERSONAL+path,null,student,null).expect(200);
        long benefit=jdbc.queryForObject("SELECT id FROM dbo.mghp_quyen_huong WHERE sinh_vien_id=?",Long.class,student.studentId());
        var oldBenefit=call("GET",MANAGER+"/quyen-huong/"+benefit,null,specialist,null).expect(200);
        var observation=JSON.createObjectNode().put("nextReviewOn","2027-02-01").put("reviewReason","Đã rà soát chu kỳ cập nhật")
                .put("cycleVerificationStatus","verified").put("updateMode","mot_lan_cap_nhat_khi_thay_doi").putNull("employmentUnitGroup");
        var observed=call("POST",MANAGER+"/quyen-huong/"+benefit+"/ghi-nhan-ra-soat",observation,specialist,oldBenefit.tag()).expect(201);
        assertThat(observed.json().path("nextReviewOn").asText()).isEqualTo("2027-02-01");
        assertThat(observed.json().path("events").size()).isEqualTo(oldBenefit.json().path("events").size()+1);
        for(String field:List.of("recognizedFrom","recognizedUntil","rate","status"))
            assertThat(observed.json().path(field)).isEqualTo(oldBenefit.json().path(field));
        call("POST",MANAGER+"/quyen-huong/"+benefit+"/yeu-cau-cap-nhat",Map.of(),specialist,observed.tag()).expect(410);
        call("GET",MANAGER+"/quyen-huong/"+benefit+"/ngu-canh-xet-duyet",null,specialist,null).expect(200);
        call("GET",MANAGER+"/quyen-huong/can-ra-soat?semesterId="+semesterId,null,specialist,null).expect(200);
        call("GET",PERSONAL+"/quyen-huong/"+benefit,null,students.get(1),null).expect(404);
        String submissionPath="/ho-so/"+applications.getFirst().applicationId()+"/phien-ban/"+applications.getFirst().submissionId();
        call("GET",PERSONAL+submissionPath,null,student,null).expect(200);
        call("GET",PERSONAL+submissionPath,null,students.get(1),null).expect(404);
        call("POST",MANAGER+"/ho-so/"+applications.getFirst().applicationId()+"/mo-lai",null,specialist,null).expect(410);
        call("POST",PERSONAL+"/ho-so/"+applications.getFirst().applicationId()+"/ban-nop",
                applications.getFirst().payload().deepCopy().put("operationId",UUID.randomUUID().toString()),student,null).expect(403);
        var inboxStudent=applications.get(1).actor(); // This student has a private supplement request.
        var inbox=call("GET",PERSONAL+"/toi/thong-bao",null,inboxStudent,null).expect(200);
        var otherInbox=call("GET",PERSONAL+"/toi/thong-bao",null,student,null).expect(200);
        var others=new java.util.HashSet<String>();
        for(var notice:otherInbox.json().path("items")) others.add(notice.path("id").asText());
        String privateNotice=null;
        for(var notice:inbox.json().path("items")) if(!others.contains(notice.path("id").asText())) { privateNotice=notice.path("id").asText();break; }
        assertThat(privateNotice).as("A broadcast notice does not prove recipient isolation").isNotNull();
        String notification=PERSONAL+"/toi/thong-bao/"+privateNotice+"/da-doc";
        call("PUT",notification,null,inboxStudent,null).expect(200);
        call("PUT",notification,null,inboxStudent,null).expect(200);
        call("PUT",notification,null,student,null).expect(404);
        var paper=applications.getFirst().payload().path("documents").get(0).path("fileId").asText();
        assertThat(binary(PERSONAL+"/tep/"+paper+"/noi-dung","application/pdf",student)).isEqualTo(samplePdf());
        call("GET",PERSONAL+"/tep/"+paper+"/noi-dung",null,students.get(1),null).expect(404);
    }

    byte[] binary(String path,String accept,Actor actor) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(60))
                .header("Authorization","Bearer "+actor.token()).header("Accept",accept).GET().build();
        var response=transport.send(request,HttpResponse.BodyHandlers.ofByteArray());
        observations.add(Map.of("method","GET","path",path,"status",response.statusCode(),"binary",true));
        assertThat(response.statusCode()).as(path+" "+(response.statusCode()==200?"":new String(response.body(),StandardCharsets.UTF_8))).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains(accept);
        return response.body();
    }

    @Test @Order(20) void A17_backpayUsesPositivePaidFeesInPastTermsAndExportsAnImmutableConfirmation() throws Exception {
        var student=applications.getFirst().actor();
        long term=id("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'Kỳ trước được gợi ý truy lĩnh','20240901','20250131',N'verified',N'Lịch mẫu kiểm thử')",prefix+"-PAST");
        String source=prefix+"-FEE";
        long fee=id("INSERT dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id,hoc_phi_da_nop,hoc_ky_ma_goc_nguon,ma_ho_so_goc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,thoi_diem_tao,thoi_diem_cap_nhat,sha256_ban_ghi_nguon,phien_ban_anh_xa,trang_thai_chuan_hoa,dang_hien_dien_nguon) VALUES(?,?,7800000,N'2410',?,?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET(),?,N'quality',N'normalized',1)",student.studentId(),term,source,sourceId,source,"a".repeat(64));
        String path=MANAGER+"/truy-linh/dot-xet/"+workingRound+"/sinh-vien/"+student.studentId();
        var current=call("GET",path,null,specialist,null).expect(200);
        call("GET",MANAGER+"/truy-linh/dot-xet",null,specialist,null).expect(200);
        call("GET",MANAGER+"/truy-linh/dot-xet/"+workingRound+"/de-xuat",null,specialist,null).expect(200);
        assertThat(current.json().path("terms").get(0).path("eligible").asBoolean()).isTrue();
        var command=Map.of("semesterIds",List.of(Long.toString(term)),"note","Ghi chú truy lĩnh riêng của sinh viên");
        call("PUT",path+"/xac-nhan",command,specialist,null).expect(428);
        jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=0 WHERE id=?",fee);
        call("PUT",path+"/xac-nhan",command,specialist,current.tag()).expect(412);
        var zero=call("GET",path,null,specialist,null).expect(200);
        assertThat(zero.json().path("terms").get(0).path("eligible").asBoolean()).isFalse();
        jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=7800000 WHERE id=?",fee);
        current=call("GET",path,null,specialist,null).expect(200);
        var saved=call("PUT",path+"/xac-nhan",command,specialist,current.tag()).expect(200);
        String export=MANAGER+"/truy-linh/dot-xet/"+workingRound+"/lan-xuat";
        var body=Map.of("operationId",UUID.randomUUID().toString(),"records",List.of(Map.of("studentId",student.studentId().toString(),"revision",saved.json().path("confirmation").path("revision").asInt())));
        var created=call("POST",export,body,specialist,null).expect(201);
        call("POST",export,body,specialist,null).expect(200);
        call("GET",export,null,specialist,null).expect(200);
        call("GET",MANAGER+"/truy-linh/dot-xet/"+workingRound+"/xac-nhan",null,specialist,null).expect(200);
        String download=created.json().path("downloadUrl").asText();
        var before=binary(download,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",specialist);
        jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=8900000 WHERE id=?",fee);
        var after=binary(download,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",specialist);
        assertThat(after).containsExactly(before);
        call("GET",path,null,student,null).expect(403);
    }

    @Test @Order(21) void A18_evidenceRequestIsIndependentOfARoundAcceptsMissingPaperAndPreservesRevisions() throws Exception {
        var application=applications.getFirst();
        long sealedVersion=Long.parseLong(decisionPath.substring(decisionPath.lastIndexOf('/')+1));
        String sealedHash=jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.mghp_phien_ban_qd WHERE id=?",String.class,sealedVersion);
        long term=id("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'Học kỳ cập nhật minh chứng','20270201','20270630',N'verified',N'Lịch mẫu kiểm thử')",prefix+"-EL");
        var contextBody=JSON.createObjectNode().put("semesterId",Long.toString(term)).put("scopeCode","hoc_phi_chuong_trinh_chinh")
                .put("policyVersionId",policies.get("M1").path("policyVersionId").asText()).putNull("roundId").put("reason","Cập nhật sau công bố, chưa cần đợt mới");
        var context=call("POST",MANAGER+"/ho-so/"+application.applicationId()+"/ngu-canh-minh-chung",contextBody,specialist,application(application).tag()).expect(201);
        String ctx=MANAGER+"/ngu-canh-minh-chung/"+context.json().path("id").asText();
        var selected=new ArrayList<String>();
        for (int i : List.of(0,2)) {
            var body=JSON.createObjectNode().put("requirementId",application.payload().path("documents").get(i).path("requirementId").asText())
                    .put("subjectKey","sinh_vien").put("reason","Cần giấy cập nhật cho kỳ tiếp").putNull("neededBy");
            context=call("POST",ctx+"/nghia-vu",body,specialist,call("GET",ctx,null,specialist,null).expect(200).tag()).expect(201);
            selected.clear();
            for(var duty:context.json().path("duties")) selected.add(duty.path("id").asText());
        }
        var issue=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Bổ sung giấy X và Y")
                .put("deadline",Instant.now().plusSeconds(3600).toString());
        issue.set("dutyIds",JSON.valueToTree(List.of(selected.getFirst())));
        var request=call("POST",ctx+"/yeu-cau",issue,specialist,context.tag()).expect(201);
        String req="/minh-chung/yeu-cau/"+request.json().path("id").asText();
        var edit=JSON.createObjectNode().put("reason","Thêm giấy Y vào yêu cầu đang mở").put("deadline",Instant.now().plusSeconds(3600).toString());
        edit.set("dutyIds",JSON.valueToTree(selected));
        request=call("PUT",MANAGER+req+"/noi-dung",edit,specialist,request.tag()).expect(200);
        assertThat(request.json().path("revisions").size()).isEqualTo(2);
        var own=call("GET",PERSONAL+req,null,application.actor(),null).expect(200);
        var response=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("revisionId",own.json().path("revisionId").asText());
        var entries=response.putArray("items");
        for(int i=0;i<2;i++) {
            var item=entries.addObject().put("itemId",own.json().path("items").get(i).path("id").asText())
                    .put("mode",i==0?"provided":"missing").putNull("sourceDocumentId").putNull("documentNumber").putNull("issuer").putNull("issuedOn").putNull("expiresOn");
            if(i==0) item.put("fileId",upload(application.actor(),samplePdf(),"minh-chung").expect(201).json().path("id").asText());
            else item.putNull("fileId");
        }
        call("POST",PERSONAL+req+"/phan-hoi",response,application.actor(),own.tag()).expect(201);
        call("POST",PERSONAL+req+"/phan-hoi",response,application.actor(),own.tag()).expect(200);
        request=call("GET",MANAGER+req,null,specialist,null).expect(200);
        call("PUT",MANAGER+req+"/noi-dung",edit,specialist,request.tag()).expect(409);
        assertThat(request.json().path("items").get(1).path("receiptMode").asText()).isEqualTo("missing");
        assertThat(request.json().path("items").get(0).path("reviewResult").isNull()).isTrue();
        call("GET",PERSONAL+req,null,students.get(1),null).expect(404);
        String itemPath=MANAGER+"/minh-chung/muc/"+request.json().path("items").get(0).path("id").asText();
        for(String kind:List.of("form","content","validity","subject","hard_copy")) {
            request=call("POST",itemPath+"/kiem-tra",JSON.createObjectNode().put("kind",kind).put("result","pass").putNull("note"),specialist,request.tag()).expect(201);
        }
        var confirmation=JSON.createObjectNode().put("result","satisfied").putNull("reason").put("expiryKind","none")
                .putNull("issuedOn").putNull("expiresOn").put("proofFrom","2027-02-01").put("proofUntil","2027-06-30").putNull("sourceConfirmationId");
        var basis=confirmation.putArray("checkIds");
        for(var check:request.json().path("items").get(0).path("checks")) basis.add(check.path("id").asText());
        var foreign=confirmation.deepCopy();
        foreign.putArray("checkIds").add(review(application).path("documents").get(0).path("checks").get(0).path("id").asText());
        call("POST",itemPath+"/xac-nhan",foreign,specialist,request.tag()).expect(400);
        request=call("POST",itemPath+"/xac-nhan",confirmation,specialist,request.tag()).expect(201);
        String missing=MANAGER+"/minh-chung/muc/"+request.json().path("items").get(1).path("id").asText();
        var absent=confirmation.deepCopy().put("result","unsatisfied").put("reason","Sinh viên chưa cung cấp giấy Y");
        absent.putArray("checkIds");
        request=call("POST",missing+"/xac-nhan",absent,specialist,request.tag()).expect(201);
        var closed=call("POST",MANAGER+req+"/hoan-tat",Map.of("reason","Đã xác minh riêng giấy có và thiếu"),specialist,request.tag()).expect(200);
        assertThat(closed.json().path("outcome").asText()).isEqualTo("partly_unsatisfied");
        for(String duty:selected) call("GET",MANAGER+"/minh-chung/nghia-vu/"+duty,null,specialist,null).expect(200);
        var nextContext=call("POST",MANAGER+"/ho-so/"+application.applicationId()+"/ngu-canh-minh-chung",contextBody,specialist,application(application).tag()).expect(201);
        assertThat(nextContext.json().path("id").asText()).isNotEqualTo(context.json().path("id").asText());
        String nextPath=MANAGER+"/ngu-canh-minh-chung/"+nextContext.json().path("id").asText();
        for(int index:List.of(0,2)) {
            var duty=JSON.createObjectNode().put("requirementId",application.payload().path("documents").get(index).path("requirementId").asText())
                    .put("subjectKey","sinh_vien").put("reason","Rà soát lại đúng giấy của vòng tiếp theo").putNull("neededBy");
            nextContext=call("POST",nextPath+"/nghia-vu",duty,specialist,nextContext.tag()).expect(201);
        }
        String reusedDuty=null;
        String remainingDuty=null;
        for(var duty:nextContext.json().path("duties")) {
            if(duty.path("requirementId").equals(application.payload().path("documents").get(0).path("requirementId"))) reusedDuty=duty.path("id").asText();
            else remainingDuty=duty.path("id").asText();
        }
        assertThat(reusedDuty).isNotNull();
        assertThat(remainingDuty).isNotNull();
        var note=call("PUT",MANAGER+"/minh-chung/nghia-vu/"+reusedDuty+"/ghi-chu",Map.of("reason","Giấy đã xác minh đủ cho cùng học kỳ"),specialist,nextContext.tag()).expect(200);
        long proof=jdbc.queryForObject("SELECT id FROM dbo.mghp_xac_nhan_minh_chung WHERE ngu_canh_id=? AND ket_qua=N'satisfied'",Long.class,context.json().path("id").asLong());
        var reused=call("PUT",MANAGER+"/minh-chung/nghia-vu/"+reusedDuty+"/tai-su-dung",Map.of("confirmationId",Long.toString(proof),"reason","Giữ nguyên căn cứ đã chốt, không xác minh giả"),specialist,note.tag()).expect(200);
        assertThat(reused.json().path("status").asText()).isEqualTo("satisfied");
        assertThat(reused.json().path("confirmationId").asLong()).isEqualTo(proof);
        var follow=JSON.createObjectNode().put("operationId",UUID.randomUUID().toString()).put("reason","Yêu cầu giấy còn thiếu của vòng mới")
                .put("deadline",Instant.now().plusSeconds(3600).toString());
        follow.putArray("dutyIds").add(remainingDuty);
        var followRequest=call("POST",nextPath+"/yeu-cau",follow,specialist,reused.tag()).expect(201);
        String followPath=MANAGER+"/minh-chung/yeu-cau/"+followRequest.json().path("id").asText();
        followRequest=call("PUT",followPath+"/han-nop",Map.of("deadline",Instant.now().plusSeconds(7200).toString(),
                "reason","Gia hạn bình thường trước hạn","exceptional",false),specialist,followRequest.tag()).expect(200);
        var cancelled=call("POST",followPath+"/huy",Map.of("reason","Kết thúc yêu cầu này để chuyên viên xử lý tiếp"),specialist,followRequest.tag()).expect(200);
        assertThat(cancelled.json().path("status").asText()).isEqualTo("cancelled");
        assertThat(call("GET",MANAGER+"/minh-chung/nghia-vu/"+remainingDuty,null,specialist,null).expect(200).json().path("status").asText()).isEqualTo("needed");
        call("POST",MANAGER+"/minh-chung/ra-soat",Map.of("semesterId",Long.toString(term)),specialist,null).expect(200);
        long obligations=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_nghia_vu_minh_chung",Long.class);
        call("POST",MANAGER+"/minh-chung/ra-soat",Map.of("semesterId",Long.toString(term)),specialist,null).expect(200);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_nghia_vu_minh_chung",Long.class)).isEqualTo(obligations);
        var unchanged=call("GET",decisionPath,null,specialist,null).expect(200);
        assertThat(unchanged.json().path("lines").path("items").size()).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.mghp_phien_ban_qd WHERE id=?",String.class,sealedVersion)).isEqualTo(sealedHash);
    }

    @Test @Order(22)
    void A19_deferredCouncilOutcomeCanBeReceivedOnceInAnotherRoundOfTheSameSemester() throws Exception {
        // This second flow creates its Council/publication preconditions through real HTTP;
        // it does not manufacture a published deferred candidate directly in SQL.
        var sourceBody = qualityRoundBody(prefix + "-DEFER-SOURCE");
        var sourceRound = call("POST", MANAGER + "/dot-xet", sourceBody, specialist, null).expect(201);
        long sourceRoundId = sourceRound.json().path("id").asLong();
        String sourcePath = MANAGER + "/dot-xet/" + sourceRoundId;
        sourceRound = call("PUT", sourcePath, sourceBody.deepCopy().put("name", "Đợt kiểm thử dời xét sau khi sửa"), specialist, sourceRound.tag()).expect(200);
        // The update response intentionally omits ETag; read the new representation before opening.
        sourceRound = call("GET", sourcePath, null, specialist, null).expect(200);
        sourceRound = call("POST", sourcePath + "/mo", null, specialist, sourceRound.tag()).expect(200);
        sourceRound = call("POST", sourcePath + "/gia-han-nhan-ho-so", Map.of("submissionDeadline",
                Instant.now().plusSeconds(9000).truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString(),
                "reason", "Gia hạn trong phạm vi hạn rà soát"), specialist, sourceRound.tag()).expect(200);
        var schedule = JSON.createObjectNode();
        for (String field : pbl6.ctsv.mghp.validator.intake.TimelineRules.FIELDS.split(",")) schedule.putNull(field);
        schedule.put("reviewDeadline", Instant.now().plusSeconds(11000).truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString());
        sourceRound = call("PUT", sourcePath + "/lich-trinh", Map.of("schedule", schedule,
                "reason", "Điều chỉnh lịch, giữ lịch sử thay đổi"), specialist, sourceRound.tag()).expect(200);
        call("GET", sourcePath + "/tien-do", null, specialist, null).expect(200);
        call("GET", sourcePath + "/lich-trinh/lich-su", null, specialist, null).expect(200);
        var deferred = register(actor("deferred", null, null, true), "M1", sourceRoundId);
        var selected = register(actor("selected", null, null, true), "M2", sourceRoundId);
        for (var application : List.of(deferred, selected)) approveOnline(application);
        call("POST", sourcePath + "/dong-nhan-ho-so", Map.of("reason", "Đã nhận đủ hồ sơ kiểm thử"), specialist,
                call("GET", sourcePath, null, specialist, null).expect(200).tag()).expect(200);

        String online = MANAGER + "/dot-xet/" + sourceRoundId + "/chot-ho-so-online";
        var preflight = call("GET", online + "?semesterId=" + semesterId, null, specialist, null).expect(200);
        call("POST", online, Map.of("semesterId", Long.toString(semesterId), "reason", "Đã xử lý hai hồ sơ"), specialist, preflight.tag()).expect(200);
        for (var application : List.of(deferred, selected)) {
            var evaluation = evaluate(application, true);
            call("POST", MANAGER + "/danh-gia/" + evaluation.json().path("id").asText() + "/xac-nhan",
                    Map.of("reason", "Đã đối chiếu bản cứng"), specialist, evaluation.tag()).expect(200);
        }
        String seal = MANAGER + "/dot-xet/" + sourceRoundId + "/dong-xet";
        preflight = call("GET", seal + "?semesterId=" + semesterId, null, specialist, null).expect(200);
        call("POST", seal, Map.of("semesterId", Long.toString(semesterId), "reason", "Nguồn đủ căn cứ"), specialist, preflight.tag()).expect(200);
        var draft = call("POST", MANAGER + "/quyet-dinh", JSON.createObjectNode()
                .put("roundId", Long.toString(sourceRoundId)).put("code", prefix + "-DEFER-QD")
                .put("type", "initial").putNull("number").putNull("date").putNull("issuingUnitId"), specialist, null).expect(201);
        long deferredEvaluation = jdbc.queryForObject("SELECT id FROM dbo.mghp_danh_gia_dieu_kien WHERE ho_so_nguon_id=? AND trang_thai_xu_ly=N'confirmed' AND la_ban_hien_hanh=1", Long.class, deferred.applicationId());
        var meeting = JSON.createObjectNode().put("minutesCode", prefix + "-DEFER-BB").putNull("reference")
                .put("meetingAt", Instant.now().minusSeconds(30).toString()).put("place", "Phòng họp kiểm thử dời xét")
                .put("reason", "Một hồ sơ được hưởng, một hồ sơ chờ xác minh tiếp");
        meeting.putArray("deferredOutcomes").addObject().put("evaluationId", Long.toString(deferredEvaluation))
                .put("reason", "Chờ xét đợt sau để bổ sung căn cứ");
        var recorded = call("POST", MANAGER + "/phien-ban-quyet-dinh/" + draft.json().path("id").asText() + "/ket-luan-hop",
                meeting, specialist, draft.tag()).expect(201);
        decisionPath = MANAGER + "/phien-ban-quyet-dinh/" + recorded.json().path("id").asText();
        var locked = call("POST", decisionPath + "/xac-nhan", Map.of("reason", "Chốt kết quả dời xét"), specialist, recorded.tag()).expect(200);
        assertThat(locked.json().path("lines").path("items").size()).isEqualTo(1);
        long candidate = jdbc.queryForObject("SELECT id FROM dbo.mghp_ung_vien_phien_ban_qd WHERE phien_ban_qd_id=? AND trang_thai_lua_chon=N'deferred'", Long.class, recorded.json().path("id").asLong());
        A13_documentsAreBoundToLockedSourcesAndSigningIsAssignedToEachActor();
        A14_eachOfFourSigningStepsStoresItsOwnVerifiedPdf();
        var publication = call("GET", decisionPath + "/cong-bo", null, specialist, null).expect(200);
        call("POST", decisionPath + "/cong-bo", Map.of("code", prefix + "-DEFER-CB", "publicNote", "Kết quả kiểm thử dời xét"), specialist, publication.tag()).expect(201);
        publicationWorker.tick();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_quyen_huong WHERE sinh_vien_id=?", Integer.class, deferred.actor().studentId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_quyen_huong WHERE sinh_vien_id=?", Integer.class, selected.actor().studentId())).isEqualTo(1);

        String rootBefore = jdbc.queryForObject("SELECT (SELECT * FROM dbo.mghp_ho_so WHERE id=? FOR JSON PATH)", String.class, deferred.applicationId());
        var targetRound = call("POST", MANAGER + "/dot-xet", qualityRoundBody(prefix + "-DEFER-TARGET"), specialist, null).expect(201);
        String target = MANAGER + "/dot-xet/" + targetRound.json().path("id").asText();
        call("POST", target + "/mo", null, specialist, targetRound.tag()).expect(200);
        var queue = call("GET", target + "/ho-so-cho-xet-tiep", null, specialist, null).expect(200);
        assertThat(queue.json().path("totalElements").asInt()).isEqualTo(1);
        var firstCommand = JSON.createObjectNode().put("operationId", UUID.randomUUID().toString());
        firstCommand.putArray("candidateIds").add(Long.toString(candidate));
        call("POST", target + "/tiep-nhan-xet-tiep", firstCommand, specialist, null).expect(428);
        var secondCommand = firstCommand.deepCopy().put("operationId", UUID.randomUUID().toString());
        Reply firstReply;
        Reply secondReply;
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { start.await(); return call("POST", target + "/tiep-nhan-xet-tiep", firstCommand, specialist, queue.tag()); });
            var second = pool.submit(() -> { start.await(); return call("POST", target + "/tiep-nhan-xet-tiep", secondCommand, specialist, queue.tag()); });
            start.countDown();
            firstReply = first.get();
            secondReply = second.get();
        }
        assertThat(List.of(firstReply.status(), secondReply.status())).contains(201);
        assertThat(List.of(firstReply.status(), secondReply.status()).stream().filter(status -> status == 201).count()).isEqualTo(1);
        assertThat(List.of(firstReply.status(), secondReply.status())).allMatch(status -> status == 201 || status == 409 || status == 412);
        var winner = firstReply.status() == 201 ? firstCommand : secondCommand;
        call("POST", target + "/tiep-nhan-xet-tiep", winner, specialist, queue.tag()).expect(200);
        var conflict = winner.deepCopy().put("operationId", UUID.randomUUID().toString());
        call("POST", target + "/tiep-nhan-xet-tiep", conflict, specialist,
                call("GET", target + "/ho-so-cho-xet-tiep", null, specialist, null).expect(200).tag()).expect(409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_luot_xet_tiep WHERE ung_vien_nguon_id=?", Integer.class, candidate)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT (SELECT * FROM dbo.mghp_ho_so WHERE id=? FOR JSON PATH)", String.class, deferred.applicationId())).isEqualTo(rootBefore);
        assertThat(call("GET", decisionPath, null, specialist, null).expect(200).json().path("datasetSha256")).isEqualTo(locked.json().path("datasetSha256"));
        String history = "/ho-so/" + deferred.applicationId() + "/lich-su-xet-tiep";
        var own = call("GET", PERSONAL + history, null, deferred.actor(), null).expect(200);
        assertThat(own.json().path("items").size()).isEqualTo(1);
        call("GET", PERSONAL + history, null, selected.actor(), null).expect(404);
        call("GET", MANAGER + "/ho-so?roundId=" + targetRound.json().path("id").asText(), null, specialist, null).expect(200);
    }

    com.fasterxml.jackson.databind.node.ObjectNode qualityRoundBody(String code) {
        var body = JSON.createObjectNode().put("code", code).put("semesterId", Long.toString(semesterId))
                .put("name", "Đợt kiểm thử xét tiếp cùng học kỳ").putNull("description")
                .put("opensAt", Instant.now().minusSeconds(3600).toString())
                .put("submissionDeadline", Instant.now().plusSeconds(7200).toString())
                .put("reviewDeadline", Instant.now().plusSeconds(10800).toString())
                .put("allowRetroactive", true).put("retroactiveMode", "theo_phap_luat")
                .put("midSemesterMode", "khoang_ngay_chuyen_vien_xac_nhan");
        var selected = body.putArray("policyVersions");
        int order = 0;
        for (var version : policies.values()) selected.addObject()
                .put("policyVersionId", version.path("policyVersionId").asText())
                .putNull("applicationTemplateFileId").put("order", ++order);
        return body;
    }

    @AfterAll void evidence() throws Exception {
        Path output = Path.of(System.getenv("MGHP_QUALITY_RUN_DIR"),"integration","http-observations-"+prefix+".json");
        Files.createDirectories(output.getParent());
        Files.writeString(output,JSON.writerWithDefaultPrettyPrinter().writeValueAsString(observations));
        var ledger=jdbc.queryForList("SELECT CONVERT(nvarchar(36),id) AS operationId,trang_thai AS state,tep_id AS fileId,ten_cloud AS cloud,ma_cong_khai AS publicId,kich_thuoc AS bytes,sha256 FROM dbo.luot_tai_tep ORDER BY id");
        Files.writeString(output.resolveSibling("file-ledger-"+prefix+".json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(ledger));
        if (transport!=null) transport.close();
        for (String field : List.of("mode","provider-id","category-id")) System.clearProperty("ctsv.mghp.signing."+field);
        for (String key : List.of("minutes-first","decision-first","last"))
            for (String field : List.of("user-id","email","authority-reference")) System.clearProperty("ctsv.mghp.signing."+key+"."+field);
    }
}
