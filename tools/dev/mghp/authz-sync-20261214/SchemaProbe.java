import java.util.Map;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/** Same entity scan/naming as Boot, ddl-auto=validate only; no application jobs, migrations or writes. */
public final class SchemaProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException("Fixed task clone only");
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(UpgradeAuthz.guardedSource());
        factory.setPackagesToScan("pbl6.ctsv");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy",
                "hibernate.implicit_naming_strategy", "org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            var emf = factory.getObject();
            if (emf == null || !emf.isOpen() || emf.getMetamodel().getEntities().isEmpty())
                throw new IllegalStateException("No validated persistence model");
            System.out.println("SCHEMA_CLONE_PASS entities=" + emf.getMetamodel().getEntities().size()
                    + " ddl-auto=validate writes=NONE application-startup=NOT_TESTED");
        } finally {
            factory.destroy();
        }
    }
}
