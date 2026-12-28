import java.io.OutputStream;
import java.io.PrintStream;
import java.util.Map;
import org.hibernate.tool.schema.spi.SchemaManagementException;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/** Hibernate validation only, no Spring application, migrations or jobs. */
public final class ValidateMappings {
    public static void main(String[] args) {
        if (args.length != 1 || !("ctsv_demo".equals(args[0]) || "sis_demo".equals(args[0]))) {
            System.err.println("Usage: ValidateMappings ctsv_demo|sis_demo");
            System.exit(2);
        }
        String database = args[0];
        boolean ctsv = database.equals("ctsv_demo");
        // Do not expose driver or framework diagnostics containing connection properties.
        PrintStream report = System.out;
        try (var quiet = new PrintStream(OutputStream.nullOutputStream())) {
            System.setOut(quiet);
            System.setErr(quiet);
            Class.forName(ctsv ? "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy"
                    : "pbl6.daotao.sync.CtProviderConfiguration", false, ValidateMappings.class.getClassLoader());
            int entities = validate(database, ctsv);
            if (ctsv && entities == 0) {
                report.println("Hibernate FAILED: no CTSV entities found");
                System.exit(1);
            }
            report.printf("Hibernate %s database=%s entities=%d%n",
                    entities == 0 ? "NOT_APPLICABLE" : "VALIDATED", database, entities);
        } catch (Exception | LinkageError failure) {
            Throwable cause = failure;
            while (cause.getCause() != null && !(cause instanceof SchemaManagementException)) {
                cause = cause.getCause();
            }
            report.println("Hibernate FAILED database=" + database + " cause=" + cause.getClass().getSimpleName());
            System.exit(1);
        }
    }

    private static int validate(String database, boolean ctsv) {
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(D2Target.dataSource(database));
        factory.setPackagesToScan(ctsv ? "pbl6.ctsv" : "pbl6.daotao");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually",
                "hibernate.physical_naming_strategy", ctsv ? "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy"
                        : "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
                "hibernate.implicit_naming_strategy", "org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            var emf = factory.getObject();
            if (emf == null || !emf.isOpen()) throw new IllegalStateException("No active persistence model");
            return emf.getMetamodel().getEntities().size();
        } finally {
            factory.destroy();
        }
    }
}
