package com.courtconnect;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The PayMongo → Xendit column rename keeps existing payments and runs only once. */
class PaymentColumnsMigrationTest {
  @Test void renamesOldColumnsAndKeepsData() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:mig-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
      st.execute("CREATE TABLE payment (id bigint primary key, paymongo_reference varchar(100) unique, paymongo_payment_id varchar(100), method varchar(30))");
      st.execute("INSERT INTO payment VALUES (1, 'cs_old', 'pay_old', 'GCash')");
    }
    var migration = new PaymentColumnsMigration().paymentColumnsRename(ds);
    migration.afterPropertiesSet();
    migration.afterPropertiesSet();   // second run: nothing left to do
    try (Connection c = ds.getConnection(); Statement st = c.createStatement();
         ResultSet rs = st.executeQuery("SELECT provider, provider_reference, provider_payment_id FROM payment WHERE id = 1")) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getString(1)).isEqualTo("PAYMONGO");
      assertThat(rs.getString(2)).isEqualTo("cs_old");
      assertThat(rs.getString(3)).isEqualTo("pay_old");
    }
  }

  @Test void newDatabaseIsLeftAlone() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:mig-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    new PaymentColumnsMigration().paymentColumnsRename(ds).afterPropertiesSet();
    try (Connection c = ds.getConnection(); ResultSet rs = c.getMetaData().getTables(null, null, "payment", null)) {
      assertThat(rs.next()).isFalse();
    }
  }
}
