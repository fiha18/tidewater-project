package com.tidewater.business;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import java.util.function.Supplier;
@Component
public class TenantTransactions {
 private final JdbcTemplate jdbc;private final TransactionTemplate transaction;
 public TenantTransactions(JdbcTemplate jdbc,PlatformTransactionManager manager){this.jdbc=jdbc;this.transaction=new TransactionTemplate(manager);}
 public <T>T run(UUID tenant,Supplier<T> action){
  if(tenant==null)throw new IllegalArgumentException("TENANT_REQUIRED");
  return transaction.execute(s->{jdbc.queryForObject("SELECT set_config('app.tenant_id', ?, true)",String.class,tenant.toString());return action.get();});
 }
 public void lock(UUID tenant){jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,tenant.toString());}
}
