package com.courtconnect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.orm.jpa.EntityManagerFactoryDependsOnPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Payment table changes on an existing database, run before Hibernate checks the schema
 * (ddl-auto=update only adds new columns; it never renames columns or changes CHECK constraints):
 *   1. PayMongo → Xendit: payment.paymongo_reference → provider_reference, paymongo_payment_id → provider_payment_id,
 *      + payment.provider (existing rows are marked PAYMONGO).
 *   2. Refund tracking (PostgreSQL): the status CHECK also allows REFUND_DUE and REFUNDED.
 *      (refunded_at / refunded_by are new nullable columns, which Hibernate adds by itself.)
 * Does nothing on a new database or once it has run.
 */
@Configuration
public class PaymentColumnsMigration {
  private static final Logger log = LoggerFactory.getLogger(PaymentColumnsMigration.class);
  static final String STATUS_CHECK = "CHECK (status IN ('PENDING','PAID','FAILED','REFUND_DUE','REFUNDED'))";

  /** Hibernate starts only after these changes. */
  @Bean static EntityManagerFactoryDependsOnPostProcessor paymentColumnsBeforeJpa(){
    return new EntityManagerFactoryDependsOnPostProcessor("paymentColumnsRename");
  }

  @Bean InitializingBean paymentColumnsRename(DataSource dataSource){
    return () -> {
      try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
        Set<String> cols = columns(c.getMetaData(), "payment");
        if (cols.isEmpty()) return;   // new database: Hibernate creates the table with the new names
        if (cols.contains("paymongo_reference") && !cols.contains("provider_reference")) {
          st.executeUpdate("ALTER TABLE payment RENAME COLUMN paymongo_reference TO provider_reference");
          log.info("payment.paymongo_reference renamed to provider_reference");
        }
        if (cols.contains("paymongo_payment_id") && !cols.contains("provider_payment_id")) {
          st.executeUpdate("ALTER TABLE payment RENAME COLUMN paymongo_payment_id TO provider_payment_id");
          log.info("payment.paymongo_payment_id renamed to provider_payment_id");
        }
        if (!cols.contains("provider")) {
          st.executeUpdate("ALTER TABLE payment ADD COLUMN provider varchar(20)");
          int n = st.executeUpdate("UPDATE payment SET provider = 'PAYMONGO'");
          log.info("payment.provider added ({} earlier payments marked PAYMONGO)", n);
        }
        if (c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("postgres")) allowRefundStatuses(st);
      } catch (SQLException e) {
        throw new IllegalStateException("Could not update the payment table: " + e.getMessage(), e);
      }
    };
  }

  /** Replaces a status CHECK that lists only PENDING/PAID/FAILED with one that also allows the refund statuses. */
  static void allowRefundStatuses(Statement st) throws SQLException {
    List<String[]> checks = new ArrayList<>();
    try (ResultSet rs = st.executeQuery("SELECT conname, pg_get_constraintdef(oid) FROM pg_constraint "
        + "WHERE conrelid = to_regclass('payment') AND contype = 'c'")) {
      while (rs.next()) checks.add(new String[]{ rs.getString(1), rs.getString(2) });
    }
    boolean allowed = false;
    for (String[] ck : checks) {
      if (!ck[1].contains("status")) continue;
      if (ck[1].contains("REFUND_DUE")) { allowed = true; continue; }
      st.executeUpdate("ALTER TABLE payment DROP CONSTRAINT \"" + ck[0].replace("\"", "") + "\"");
      log.info("payment: old status check {} dropped", ck[0]);
    }
    if (!allowed) {
      st.executeUpdate("ALTER TABLE payment ADD CONSTRAINT ck_payment_status " + STATUS_CHECK);
      log.info("payment: status may now be REFUND_DUE or REFUNDED");
    }
  }

  private static Set<String> columns(DatabaseMetaData md, String table) throws SQLException {
    Set<String> out = new HashSet<>();
    for (String t : new String[]{ table, table.toUpperCase(Locale.ROOT) })
      try (ResultSet rs = md.getColumns(null, null, t, null)) {
        while (rs.next()) {
          String schema = rs.getString("TABLE_SCHEM");
          if (schema == null || schema.equalsIgnoreCase("public")) out.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
        }
      }
    return out;
  }
}
