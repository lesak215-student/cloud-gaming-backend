package app.integration;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

public abstract class AbstractPostgresIntegrationTest {

    private static final String EXTERNAL_TEST_DB_URL = System.getenv("TEST_DB_URL");
    private static final String EXTERNAL_TEST_DB_USER = System.getenv("TEST_DB_USERNAME");
    private static final String EXTERNAL_TEST_DB_PASS = System.getenv("TEST_DB_PASSWORD");

    private static final PostgreSQLContainer<?> POSTGRES = initContainer();

    private static PostgreSQLContainer<?> initContainer() {
        if (EXTERNAL_TEST_DB_URL != null && !EXTERNAL_TEST_DB_URL.isBlank()) {
            return null;
        }
        PostgreSQLContainer<?> container = new PostgreSQLContainer<>("postgres:18-alpine")
                .withDatabaseName("cloud_gaming_test")
                .withUsername("test_user")
                .withPassword("test_pass");
        container.start();
        return container;
    }

    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> EXTERNAL_TEST_DB_URL);
            registry.add("spring.datasource.username", () -> EXTERNAL_TEST_DB_USER != null ? EXTERNAL_TEST_DB_USER : "postgres");
            registry.add("spring.datasource.password", () -> EXTERNAL_TEST_DB_PASS != null ? EXTERNAL_TEST_DB_PASS : "");
        }
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }
}
