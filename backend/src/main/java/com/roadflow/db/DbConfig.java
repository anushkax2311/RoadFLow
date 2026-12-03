package com.roadflow.db;

import com.roadflow.admin.AdminService;
import com.roadflow.dashboard.DashboardService;
import com.roadflow.rfi.RfiService;
import java.sql.Connection;
import java.time.Clock;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Connects the plain Java database code to Spring's connection pool and transactions. */
@Configuration
public class DbConfig {

    @Bean
    Db db(DataSource dataSource) {
        return new JdbcDb(new JdbcDb.Connections() {
            @Override
            public Connection acquire() {
                return DataSourceUtils.getConnection(dataSource);
            }

            @Override
            public void release(Connection connection) {
                DataSourceUtils.releaseConnection(connection, dataSource);
            }
        });
    }

    @Bean
    Transactions transactions(PlatformTransactionManager manager) {
        TransactionTemplate template = new TransactionTemplate(manager);
        return new Transactions() {
            @Override
            public <T> T run(Supplier<T> work) {
                return template.execute(status -> work.get());
            }
        };
    }

    @Bean
    RfiService rfiService(Db db, Transactions transactions, Clock clock) {
        return new RfiService(db, transactions, clock);
    }

    @Bean
    DashboardService dashboardService(Db db, Transactions transactions, Clock clock,
            RfiService users) {
        return new DashboardService(db, transactions, clock, users);
    }

    @Bean
    AdminService adminService(Db db, Transactions transactions, Clock clock, RfiService users,
            PasswordEncoder passwords) {
        return new AdminService(db, transactions, clock, users, passwords::encode);
    }
}
