package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config.QuyTacConfiguration;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.controller.QuyTacController;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.DotXetController;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.QuyTacSqlFixtures;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** HB04-061..063: real browser/loopback HTTP -> MockMvc production controllers/access/services
 * -> real JPA/Foundation provider/SQL. Auth token verification/identity/role lookup are MOCK.
 * The HTTP bridge marshals requests onto the owner thread's one rollback transaction.
 * This is NOT Tomcat/JWT/DEV or a commit/concurrency test. No production bridge is registered. */
class DauVaoDotXetBrowserSqlIT {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final BlockingQueue<Runnable> requests=new LinkedBlockingQueue<>();
    JdbcTemplate jdbc,snapshots;
    long insert(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    @Test void browserSavesProgrammeScopeAndEveryExplicitConfigurationWithoutTouchingExistingData() throws Exception {
        var ds=ScholarshipTestDatabase.source();jdbc=new JdbcTemplate(ds);
        Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND TRY_CONVERT(int,version) BETWEEN 1 AND 46",Integer.class)).isEqualTo(46);
        assertThat(jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history",Integer.class)).isEqualTo(46);
        // Keep the preservation probe connected throughout the journey. Do not churn eight
        // fresh SQL logins after Chrome/ORM allocation on a memory-constrained DEV2022 host.
        try(var probe=ds.getConnection()){
        snapshots=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(probe,true));
        var before=existingData();
        var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong","pbl6.ctsv.hocbong","pbl6.ctsv.hocbong");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        var em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());var tx=new TransactionTemplate(manager);tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        try {
            tx.executeWithoutResult(status->{status.setRollbackOnly();
                String marker="SYN-HB-HI-"+UUID.randomUUID();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_ky WHERE ma IN(N'8720',N'8810',N'8820')",Integer.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2",Integer.class)).isZero();
                long user=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",marker+"@example.invalid");
                long studentUser=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",marker+"-sv@example.invalid");
                long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);
                long prior=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8720',N'SYN Kỳ trước','2088-01-01')");
                long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8810',N'SYN Kỳ thực hành HB h/i','2088-09-01')");
                long future=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8820',N'SYN Kỳ sau','2089-01-01')");
                long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'Ngành thực hành HB h/i')",marker);
                long a=programme(marker+"-A","CTĐT thực hành A",major,prior,"CN"),b=programme(marker+"-B","CTĐT thực hành B",major,term,"KS"),c=programme(marker+"-C","CTĐT kỳ sau chưa khả dụng",major,future,"CN");
                for(long programme:new long[]{a,b,c})jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)",marker+programme,programme);
                long quyTac=QuyTacSqlFixtures.bootstrap(jdbc);
                var cv=new AuthAccess.Principal("hi-cv",UUID.randomUUID(),0);var sv=new AuthAccess.Principal("hi-sv",UUID.randomUUID(),0);
                var auth=mock(AuthAccess.class);when(auth.verifyAccessToken("hi-specialist")).thenReturn(cv);when(auth.verifyAccessToken("hi-student")).thenReturn(sv);
                var identities=mock(FoundationAccess.class);when(identities.identify(cv,true)).thenReturn(new FoundationAccess.Identity(user,null,cv));when(identities.identify(sv,true)).thenReturn(new FoundationAccess.Identity(studentUser,71L,sv));
                var roles=mock(FoundationRoleAccess.class);when(roles.findActiveGlobalRole(user,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(role)));
                when(roles.findActiveGlobalRole(studentUser,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.empty());
                try(var context=new AnnotationConfigApplicationContext()){
                    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","http://127.0.0.1:5174")));
                    context.registerBean(jakarta.persistence.EntityManager.class,()->em);context.registerBean(JdbcTemplate.class,()->jdbc);context.registerBean(ObjectMapper.class,()->json);
                    context.registerBean(org.springframework.transaction.PlatformTransactionManager.class,()->manager);
                    context.registerBean(AuthAccess.class,()->auth);context.registerBean(FoundationAccess.class,()->identities);context.registerBean(FoundationRoleAccess.class,()->roles);
                    var terms=new FoundationRepository(em,jdbc);context.registerBean(AcademicSemesterSource.class,()->terms);context.registerBean(ScholarshipScopeSource.class,()->new ScholarshipScopeRepository(jdbc,terms,json));
                    context.register(Class.forName("pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config.QuyTacConfiguration"),DotXetConfiguration.class,DotXetController.class,pbl6.ctsv.hocbong.kkht.cauhinh.quytac.controller.QuyTacController.class,HocBongErrors.class);context.refresh();
                    var mvc=MockMvcBuilders.standaloneSetup(context.getBean(DotXetController.class),context.getBean(pbl6.ctsv.hocbong.kkht.cauhinh.quytac.controller.QuyTacController.class)).setControllerAdvice(context.getBean(HocBongErrors.class)).build();
                    runBrowser(mvc,Map.of("CTSV_HB_SOURCE_ID",""+term,"CTSV_HB_MAJOR_ID",""+major,"CTSV_HB_PROGRAM_A",""+a,"CTSV_HB_PROGRAM_B",""+b,"CTSV_HB_PROGRAM_FUTURE",""+c,"CTSV_HB_RULE_ID",""+quyTac));
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.kkht_dot_xet WHERE nguoi_tao_id=?",Integer.class,user)).isEqualTo(1);
                    var root=jdbc.queryForMap("SELECT phien_ban_dau_vao,loc_loai_ctdt,ap_dung_dieu_kien_tot_nghiep FROM dbo.kkht_dot_xet WHERE nguoi_tao_id=?",user);
                    assertThat(root.get("phien_ban_dau_vao")).isEqualTo(8);assertThat(root.get("loc_loai_ctdt")).isEqualTo("KHONG_LOC");assertThat(root.get("ap_dung_dieu_kien_tot_nghiep")).isEqualTo(true);
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.kkht_pham_vi_dot WHERE tao_boi=?",Integer.class,user)).isEqualTo(2);
                    assertThat(jdbc.queryForObject("SELECT da_su_dung_luc FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",java.time.OffsetDateTime.class,quyTac)).isNotNull();
                }catch(Exception e){throw new AssertionError(e);}
            });
        }finally{factory.destroy();}
        assertThat(existingData()).isEqualTo(before);
        for(String table:List.of("nguoi_dung","nganh_quoc_gia","chuong_trinh_dao_tao","sinh_vien")){
            String column=switch(table){case "nguoi_dung"->"dia_chi_email";case "sinh_vien"->"mssv";default->"ma";};
            assertThat(snapshots.queryForObject("SELECT COUNT(*) FROM dbo."+table+" WHERE "+column+" LIKE N'SYN-HB-HI-%'",Integer.class)).isZero();
        }
        System.out.println("HB-HI preservation PASS: eight table counts/checksums unchanged, fixture zero, V46/Hibernate validated; no DEV writes.");
        }
    }
    long programme(String code,String name,long major,long term,String type){return insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,?,?,?,?)",code,name,major,term,type);}
    Map<String,List<Object>> existingData(){var data=new LinkedHashMap<String,List<Object>>();for(String table:List.of("nguoi_dung","hb_hoc_ky","hb_anh_xa_ky_nguon","kkht_dot_xet","hb_nhat_ky","kkht_pham_vi_dot","kkht_nhom_pham_vi","kkht_phien_ban_quy_tac"))snapshots.query("SELECT COUNT_BIG(*),CHECKSUM_AGG(BINARY_CHECKSUM(*)) FROM dbo."+table,r->{data.put(table,Arrays.asList(r.getObject(1),r.getObject(2)));});return data;}
    void runBrowser(MockMvc mvc,Map<String,String> fixture) throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var executor=Executors.newFixedThreadPool(4);server.setExecutor(executor);
        // Serve the production frontend build on the same test server. No Vite process or DEV launcher.
        var dist=Path.of("frontend/dist").toRealPath();assertThat(Files.isRegularFile(dist.resolve("index.html"))).isTrue();
        server.createContext("/",exchange->{
            try{
                String path=exchange.getRequestURI().getPath();var file=dist.resolve("."+path).normalize();
                if(!file.startsWith(dist)){exchange.sendResponseHeaders(404,-1);return;}
                if(!Files.isRegularFile(file)&&!path.substring(path.lastIndexOf('/')+1).contains("."))file=dist.resolve("index.html");
                if(!Files.isRegularFile(file)||!file.toRealPath().startsWith(dist)){exchange.sendResponseHeaders(404,-1);return;}
                String name=file.getFileName().toString(),mime=name.endsWith(".js")?"text/javascript":name.endsWith(".css")?"text/css":name.endsWith(".svg")?"image/svg+xml":name.endsWith(".json")?"application/json":name.endsWith(".woff2")?"font/woff2":name.endsWith(".png")?"image/png":"text/html; charset=utf-8";
                exchange.getResponseHeaders().set("Content-Type",mime);exchange.getResponseHeaders().set("Cache-Control","no-store");byte[] bytes=Files.readAllBytes(file);exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);
            }finally{exchange.close();}
        });
        server.createContext("/api/ctsv/hoc-bong",exchange->{
            var future=new CompletableFuture<org.springframework.mock.web.MockHttpServletResponse>();
            var headers=exchange.getRequestHeaders();byte[] body=exchange.getRequestBody().readAllBytes();String uri=exchange.getRequestURI().toString(),method=exchange.getRequestMethod();
            requests.add(()->{try{var request=MockMvcRequestBuilders.request(HttpMethod.valueOf(method),URI.create(uri)).content(body);headers.forEach((k,v)->request.header(k,v.toArray()));future.complete(mvc.perform(request).andReturn().getResponse());}catch(Throwable e){future.completeExceptionally(e);}});
            try{var response=future.get(25,TimeUnit.SECONDS);for(String name:response.getHeaderNames())exchange.getResponseHeaders().put(name,new ArrayList<>(response.getHeaders(name)));byte[] bytes=response.getContentAsByteArray();exchange.sendResponseHeaders(response.getStatus(),bytes.length);exchange.getResponseBody().write(bytes);}catch(Exception e){exchange.sendResponseHeaders(500,-1);}finally{exchange.close();}
        });server.start();Process node=null;
        try{
            String origin="http://127.0.0.1:"+server.getAddress().getPort();
            var command=new ProcessBuilder("node","frontend/e2e/hocbong-round-inputs-sql.mjs");command.environment().putAll(fixture);command.environment().put("CTSV_HB_HTTP_BRIDGE",origin);command.environment().put("CTSV_FRONTEND_ORIGIN",origin);
            command.redirectErrorStream(true);command.redirectOutput(Path.of("target/t03-3hi-browser-sql.log").toFile());node=command.start();long until=System.nanoTime()+Duration.ofMinutes(3).toNanos();
            while(node.isAlive()&&System.nanoTime()<until){var task=requests.poll(100,TimeUnit.MILLISECONDS);if(task!=null)task.run();}
            assertThat(node.isAlive()).as("browser deadline; inspect target/t03-3hi-browser-sql.log").isFalse();
            assertThat(node.exitValue()).as("browser SQL journey; inspect target/t03-3hi-browser-sql.log").isZero();
            System.out.println(Files.readString(Path.of("target/t03-3hi-browser-sql.log")));
        }finally{if(node!=null&&node.isAlive())node.destroyForcibly();server.stop(0);executor.shutdownNow();}
    }
}
