package taskkit;

import jakarta.persistence.Entity;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.repository.Repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.ControllerAdvice;

import javax.sql.DataSource;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The harness side of a code task on Spring Data JPA: what Spring Boot's
 * auto-configuration would set up, done by hand because the sandbox has no Boot.
 *
 * <pre>
 * TaskApp app = TaskApp.start("orders",
 *         "create table orders (id bigint auto_increment primary key, sku varchar(20))",
 *         Order.class, OrderRepository.class, OrderService.class, OrderController.class);
 * MockMvc mvc = app.mvc();
 * app.jdbc().update("delete from orders");
 * </pre>
 *
 * <p>Each class given is sorted by what it is: an {@code @Entity} becomes a
 * Hibernate managed type, an interface extending a Spring Data
 * {@link Repository} gets its implementation from Spring Data, and any other
 * class becomes a bean of the context, its constructor dependencies injected
 * and {@code @Transactional} applied through a proxy. The schema comes from
 * the harness (Hibernate creates nothing), and column names follow Spring
 * Boot's default: {@code displayName} maps to {@code display_name}.
 */
public final class TaskApp implements AutoCloseable {

    private final AnnotationConfigApplicationContext context;

    private TaskApp(AnnotationConfigApplicationContext context) {
        this.context = context;
    }

    /**
     * Starts an in-memory H2 database named {@code database}, runs the schema
     * statements on it, then starts the context with the given classes.
     */
    public static TaskApp start(String database, String schema, Class<?>... classes) {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1");
        if (schema != null && !schema.isBlank()) {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            for (String statement : schema.split(";")) {
                if (!statement.isBlank()) {
                    jdbc.execute(statement);
                }
            }
        }

        List<String> entities = new ArrayList<>();
        List<Class<?>> repositories = new ArrayList<>();
        List<Class<?>> beans = new ArrayList<>();
        for (Class<?> type : classes) {
            if (type.isAnnotationPresent(Entity.class)) {
                entities.add(type.getName());
            } else if (type.isInterface() && Repository.class.isAssignableFrom(type)) {
                repositories.add(type);
            } else if (!type.isInterface() && !Modifier.isAbstract(type.getModifiers())) {
                beans.add(type);
            } else {
                throw new IllegalArgumentException(type.getName()
                        + " is neither an @Entity, a Spring Data repository nor a concrete class");
            }
        }

        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean("dataSource", DataSource.class, () -> dataSource);
        context.registerBean("entityManagerFactory", LocalContainerEntityManagerFactoryBean.class, () -> {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setManagedTypes(PersistenceManagedTypes.of(entities, List.of()));
            factory.setJpaPropertyMap(Map.of(
                    "hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class.getName(),
                    "hibernate.hbm2ddl.auto", "none"));
            return factory;
        });
        context.registerBean("transactionManager", JpaTransactionManager.class);
        context.register(TransactionConfig.class);
        for (Class<?> repository : repositories) {
            RootBeanDefinition definition = new RootBeanDefinition(JpaRepositoryFactoryBean.class);
            definition.getConstructorArgumentValues().addGenericArgumentValue(repository);
            definition.setAttribute(FactoryBean.OBJECT_TYPE_ATTRIBUTE, repository);
            context.registerBeanDefinition(beanName(repository), definition);
        }
        for (Class<?> bean : beans) {
            context.registerBean(beanName(bean), bean);
        }
        context.refresh();
        return new TaskApp(context);
    }

    /** The bean of that type: a repository, a service, a controller. */
    public <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    /** Plain SQL on the same database, for resetting rows and checking what was stored. */
    public JdbcTemplate jdbc() {
        return new JdbcTemplate(context.getBean(DataSource.class));
    }

    /** Runs code in one transaction, as a {@code @Transactional} method would. */
    public TransactionTemplate tx() {
        return new TransactionTemplate(context.getBean(JpaTransactionManager.class));
    }

    /** MockMvc over every controller and controller advice among the given classes. */
    public MockMvc mvc() {
        Object[] controllers = context.getBeansWithAnnotation(Controller.class).values().toArray();
        Object[] advice = context.getBeansWithAnnotation(ControllerAdvice.class).values().toArray();
        return MockMvcBuilders.standaloneSetup(controllers).setControllerAdvice(advice).build();
    }

    @Override
    public void close() {
        context.close();
    }

    private static String beanName(Class<?> type) {
        String simple = type.getSimpleName();
        return Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class TransactionConfig {
    }
}
