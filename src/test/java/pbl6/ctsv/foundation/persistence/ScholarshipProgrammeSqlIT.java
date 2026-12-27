package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;

/** Real programme/roster SQL and two-session locks. Semester boundary uses a minimal SQL
 * fixture adapter; real Foundation semester/JPA composition is covered by round SQL suites.
 * Normal fixtures roll back. Lock cases commit only their own source fixture then delete
 * those exact marked IDs, so fixture INSERT locks cannot masquerade as source read locks.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScholarshipProgrammeSqlIT {
    DataSource ds;JdbcTemplate jdbc;TransactionTemplate tx;ScholarshipScopeSource source;
    String rosterSql;Object[] rosterArgs;
    @BeforeAll void guardedTarget() throws Exception {
        ds=ScholarshipTestDatabase.source();
        // Observe the real prepared query, without mocking SQL results or transaction behavior.
        jdbc=new JdbcTemplate(ds) {
            @Override public <T> List<T> query(String sql,org.springframework.jdbc.core.RowMapper<T> mapper,Object...args) {
                if(sql.contains("WHERE s.chuong_trinh_hien_tai_id IN")){rosterSql=sql;rosterArgs=args.clone();}
                return super.query(sql,mapper,args);
            }
        };
        tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var semesters=new AcademicSemesterSource() {
            public java.util.Map<Long,String> codesById(java.util.List<Long> ids){throw new UnsupportedOperationException();}
            public Page findPage(String q,int p,int s){throw new UnsupportedOperationException();}
            public Page findStartedPage(LocalDate d,int p,int s){throw new UnsupportedOperationException();}
            public Optional<Semester> findById(long id){return jdbc.query("SELECT id,ma,ngay_bat_dau,dang_hien_dien_nguon FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE id=?",
                (r,i)->new Semester(r.getLong(1),r.getString(2),null,null,r.getDate(3)==null?null:r.getDate(3).toLocalDate(),null,null,r.getBoolean(4),null),id).stream().findFirst();}
        };
        source=new ScholarshipScopeRepository(jdbc,semesters,new ObjectMapper());
    }
    @Test void programmeStartUsesSemesterCodeAndInclusiveCutoffNotForeignKeyOrder() {
        fixture(f->{
            assertThat(f.prior()).isGreaterThan(f.term()); // IDs deliberately opposite chronology
            assertThat(source.programCatalog(f.term()).programs()).extracting(ScholarshipScopeSource.Program::programId).containsExactly(f.p1(),f.p2());
            assertThat(source.programCatalog(f.term()).programs().getFirst().startSemesterCode()).isEqualTo("8720");
        });
    }
    @Test void rosterNeedsNeitherCohortNorIndividualAdmissionAndOnlyReadsChosenProgrammes() {
        fixture(f->{
            var before=source.programRoster(f.term(),List.of(f.p1()));
            assertThat(before.counts()).containsExactly(new ScholarshipScopeSource.ProgramCount(f.p1(),2));
            jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?",f.outside());
            assertThat(source.programRoster(f.term(),List.of(f.p1())).revision()).isEqualTo(before.revision());
            assertThat(jdbc.queryForObject("SELECT khoa_hoc_hien_tai_id FROM dbo.sinh_vien WHERE id=?",Long.class,f.s1())).isNull();
            assertThat(jdbc.queryForObject("SELECT hoc_ky_bat_dau_nguon_id FROM dbo.sinh_vien WHERE id=?",Long.class,f.s1())).isNull();
            jdbc.update("UPDATE dbo.sinh_vien SET hoc_ky_bat_dau_nguon_id=? WHERE id=?",f.future(),f.s1());
            assertThat(source.programRoster(f.term(),List.of(f.p1())).counts()).containsExactly(new ScholarshipScopeSource.ProgramCount(f.p1(),2));
        });
    }
    @Test void catalogueDoesNotDependOnAnyStudentRowsOrTheirNullAdmission() {
        fixture(f->{String before=source.programCatalog(f.term()).revision();
            jdbc.update("DELETE dbo.sinh_vien WHERE mssv LIKE ?",f.prefix()+"%");
            assertThat(source.programCatalog(f.term()).revision()).isEqualTo(before);
            assertThat(source.programCatalog(f.term()).programs()).hasSize(2);
        });
    }
    @Test void startMissingInvalidOrAbsentReferenceOnlyMakesThatProgrammeUnavailable() {
        fixture(f->{
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET hoc_ky_bat_dau_id=NULL WHERE id=?",f.p1());
            assertThat(source.programCatalog(f.term()).programs()).extracting(ScholarshipScopeSource.Program::programId).containsExactly(f.p2());
            jdbc.update("UPDATE dbo.hoc_ky SET ma=N'bad' WHERE id=?",f.prior());
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET hoc_ky_bat_dau_id=? WHERE id=?",f.prior(),f.p1());
            assertThat(source.programCatalog(f.term()).programs()).hasSize(1);
            jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE id=?",f.term());
            assertThatThrownBy(()->source.programCatalog(f.term())).isInstanceOf(FoundationAccess.Failure.class);
        });
    }
    @Test void programmeLabelsTypeAndStartChangeCatalogueWhileMembershipHasItsOwnRevision() {
        fixture(f->{String catalogue=source.programCatalog(f.term()).revision(),roster=source.programRoster(f.term(),List.of(f.p1())).revision();
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'changed',loai_ctdt_nguon=N'KS',hoc_ky_bat_dau_id=? WHERE id=?",f.term(),f.p1());
            assertThat(source.programCatalog(f.term()).revision()).isNotEqualTo(catalogue);
            assertThat(source.programRoster(f.term(),List.of(f.p1())).revision()).isEqualTo(roster);
            jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?",f.s1());
            assertThat(source.programRoster(f.term(),List.of(f.p1())).revision()).isNotEqualTo(roster);
        });
    }
    @Test void emptyRosterIsZeroAnd2000IdsStayWithinSqlServerParameterLimit() {
        fixture(f->{jdbc.update("DELETE dbo.sinh_vien WHERE mssv LIKE ?",f.prefix()+"%");
            assertThat(source.programRoster(f.term(),List.of(f.p1())).counts()).containsExactly(new ScholarshipScopeSource.ProgramCount(f.p1(),0));
            var ids=java.util.stream.LongStream.rangeClosed(1,2000).boxed().toList();
            assertThat(source.programRoster(f.term(),ids).counts()).hasSize(2000).allSatisfy(c->assertThat(c.studentCount()).isZero());
        });
    }
    @Test void selectedRosterUsesIndexSeekWithFiveThousandOutsideStudents() {
        fixture(f->{
            jdbc.update("""
                WITH digit(n) AS(SELECT n FROM(VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9))d(n)),
                number(n) AS(SELECT TOP(5000) ROW_NUMBER() OVER(ORDER BY a.n,b.n,c.n,d.n) FROM digit a CROSS JOIN digit b CROSS JOIN digit c CROSS JOIN digit d)
                INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) SELECT ?+N'-bulk'+CONVERT(nvarchar(5),n),? FROM number
                """,f.prefix(),f.p3());
            long start=System.nanoTime();var catalogue=source.programCatalog(f.term());long catalogNanos=System.nanoTime()-start;
            start=System.nanoTime();var roster=source.programRoster(f.term(),List.of(f.p1()));long rosterNanos=System.nanoTime()-start;
            assertThat(catalogue.programs()).hasSize(2);
            assertThat(roster.counts()).containsExactly(new ScholarshipScopeSource.ProgramCount(f.p1(),2));
            var connection=org.springframework.jdbc.datasource.DataSourceUtils.getConnection(ds);
            try(var settings=connection.createStatement();var command=connection.prepareStatement(rosterSql)) {
                settings.execute("SET STATISTICS XML ON");
                try {
                    for(int i=0;i<rosterArgs.length;i++)command.setObject(i+1,rosterArgs[i]);
                    int returned=0;String plan=null;boolean result=command.execute();
                    while(result||command.getUpdateCount()!=-1) {
                        if(result) try(var rows=command.getResultSet()) {
                            while(rows.next()) {String value=rows.getString(1);if(value.startsWith("<ShowPlanXML"))plan=value;else returned++;}
                        }
                        result=command.getMoreResults();
                    }
                    assertThat(returned).as("actual query returns selected rows only").isEqualTo(2);
                    assertThat(plan).as("actual SQL Server execution plan").contains("PhysicalOp=\"Index Seek\"","ix_sinh_vien_chuong_trinh_hien_tai_id");
                    System.out.printf(Locale.ROOT,"HB05 performance probe: 5004 fixture students, 2 catalogue programmes, 2 selected rows, catalogue=%.3fms roster=%.3fms, actual Index Seek%n",catalogNanos/1_000_000.0,rosterNanos/1_000_000.0);
                } finally {settings.execute("SET STATISTICS XML OFF");}
            }catch(SQLException e){throw new AssertionError(e);}
            finally {org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(connection,ds);}
        });
    }
    @ParameterizedTest @ValueSource(strings={"programme","student","phantom","outside"})
    void actualReadLocksProtectSelectedInputWithoutBlockingExistingOutsideStudent(String kind) throws Exception {
        Fixture f=tx.execute(status->seed());
        try {
            tx.executeWithoutResult(status->{
                if(kind.equals("programme")) source.programCatalog(f.term());else source.programRoster(f.term(),List.of(f.p1()));
                if(kind.equals("outside")) {
                    try{assertThat(mutate(f,kind,1000)).as("outside student must not be locked by selected roster").isOne();}
                    catch(SQLException e){throw new AssertionError(e);}
                } else {
                    SQLException error=Assertions.assertThrows(SQLException.class,()->mutate(f,kind,300));
                    assertThat(error.getErrorCode()).isEqualTo(1222);
                }
            });
            assertThat(mutate(f,kind,3000)).as("source locks release at caller commit").isOne();
        } finally {tx.executeWithoutResult(status->cleanup(f));}
    }
    private int mutate(Fixture f,String kind,int timeout) throws SQLException {
        String sql=switch(kind) {
            case "programme"->"UPDATE dbo.chuong_trinh_dao_tao SET ten=ten WHERE id=?";
            case "student","outside"->"UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=dang_hien_dien_nguon WHERE id=?";
            case "phantom"->"INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)";
            default->throw new AssertionError(kind);
        };
        try(var c=ds.getConnection()){c.setAutoCommit(false);
            try(var settings=c.createStatement();var command=c.prepareStatement(sql)) {
                settings.execute("SET LOCK_TIMEOUT "+timeout);
                if(kind.equals("phantom")){command.setString(1,f.prefix()+"-phantom");command.setLong(2,f.p1());}
                else command.setLong(1,kind.equals("programme")?f.p1():kind.equals("outside")?f.outside():f.s1());
                return command.executeUpdate();
            }finally{c.rollback();}
        }
    }
    private void fixture(Consumer<Fixture> work){tx.executeWithoutResult(status->{status.setRollbackOnly();work.accept(seed());});}
    private Fixture seed() {
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma IN(N'8720',N'8810',N'8820')",Long.class)).as("reserved synthetic semesters must be free").isZero();
        String p="SYN-HB05-"+UUID.randomUUID();
        long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8810',?,'2088-09-01')",p);
        long prior=insert("INSERT dbo.hoc_ky(ma,ten) OUTPUT INSERTED.id VALUES(N'8720',?)",p);
        long future=insert("INSERT dbo.hoc_ky(ma,ten) OUTPUT INSERTED.id VALUES(N'8820',?)",p);
        long major=insert("INSERT dbo.nganh_quoc_gia(ma) OUTPUT INSERTED.id VALUES(?)",p);
        long p1=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN P1',?,?,N'CN')",p+"-P1",major,prior);
        long p2=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id) OUTPUT INSERTED.id VALUES(?,N'SYN P2',?,?)",p+"-P2",major,term);
        long p3=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id) OUTPUT INSERTED.id VALUES(?,N'SYN P3',?,?)",p+"-P3",major,future);
        long s1=student(p,p1);student(p,p1);student(p,p2);long outside=student(p,p3);
        return new Fixture(p,term,prior,future,major,p1,p2,p3,s1,outside);
    }
    private long student(String prefix,long program){return insert("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,?)",prefix+"-"+UUID.randomUUID().toString().substring(0,8),program);}
    private long insert(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private void cleanup(Fixture f) {
        jdbc.update("DELETE dbo.sinh_vien WHERE mssv LIKE ?",f.prefix()+"%");
        jdbc.update("DELETE dbo.chuong_trinh_dao_tao WHERE id IN(?,?,?) AND ma LIKE ?",f.p1(),f.p2(),f.p3(),f.prefix()+"%");
        jdbc.update("DELETE dbo.nganh_quoc_gia WHERE id=? AND ma=?",f.major(),f.prefix());
        jdbc.update("DELETE dbo.hoc_ky WHERE id IN(?,?,?) AND ten=?",f.term(),f.prior(),f.future(),f.prefix());
    }
    private record Fixture(String prefix,long term,long prior,long future,long major,long p1,long p2,long p3,long s1,long outside){}
}
