/**
 * Internal DRL JPA mappings kept in sync for Hibernate {@code ddl-auto=validate},
 * never a cross-module API or HTTP representation.
 * SQL identifiers are quoted and preserved by
 * {@link pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy}: Boot's
 * default transforms even quoted names, while Vietnamese collation distinguishes
 * some mixed-case digraphs from their lower-case spelling. Non-DRL identifiers
 * retain Boot's default naming behavior. Foreign keys remain scalar CTSV IDs.
 * DRL application services access SQL Server via explicit {@code JdbcTemplate}
 * queries inside caller transactions; {@link pbl6.ctsv.drl.config.DrlConfiguration}
 * registers only the naming strategy, Hibernate metadata default and authz contributor.
 */
package pbl6.ctsv.drl.entity;
