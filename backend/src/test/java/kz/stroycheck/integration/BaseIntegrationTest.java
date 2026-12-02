package kz.stroycheck.integration;

import kz.stroycheck.service.EmailService;
import kz.stroycheck.service.SmsService;
import kz.stroycheck.service.StorageService;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

// TZ-9: the design worker and watchdog exist only in the context of DesignGenerationIT. Contexts of other ITs stay
// cached and would otherwise compete for design-generation messages (same Kafka group) with mocks that know
// nothing about that test. A subclass property of the same name wins over this one.
@org.springframework.test.context.TestPropertySource(properties = "stroycheck.design.enabled=false")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class BaseIntegrationTest {

    public static PostgreSQLContainer<?> postgresContainer = new PostgreSQLContainer<>("postgres:15-alpine")
            .withDatabaseName("stroycheck_test")
            .withUsername("test")
            .withPassword("test");

    public static KafkaContainer kafkaContainer =
            new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.4.0"));

    public static GenericContainer<?> redisContainer =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    static {
        postgresContainer.start();
        kafkaContainer.start();
        redisContainer.start();
    }

    @MockBean
    protected EmailService emailService;

    @MockBean
    protected SmsService smsService;

    @MockBean
    protected StorageService storageService;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanDatabase() throws InterruptedException {
        // milestone_events, contract_changes and milestone_acts are append-only (triggers block TRUNCATE); test
        // cleanup bypasses triggers for this session only. Statements run on one connection because they are sent
        // as a single command.
        // Kafka consumers of the previous test (e.g. act generation after a milestone is accepted) may still write
        // to the same tables, so TRUNCATE can hit a deadlock: retry a few times.
        String sql = "SET session_replication_role = replica; "
                + "TRUNCATE TABLE milestone_events, milestone_acts, contract_changes, contracts, milestones, invoices,"
                + " reviews, disputes, orders, users CASCADE; SET session_replication_role = DEFAULT";
        for (int attempt = 1; ; attempt++) {
            try {
                jdbcTemplate.execute(sql);
                return;
            } catch (org.springframework.dao.PessimisticLockingFailureException e) {
                if (attempt == 5) {
                    throw e;
                }
                Thread.sleep(200L * attempt);
            }
        }
    }

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        // PostgreSQL
        registry.add("spring.datasource.url", postgresContainer::getJdbcUrl);
        registry.add("spring.datasource.username", postgresContainer::getUsername);
        registry.add("spring.datasource.password", postgresContainer::getPassword);
        registry.add("spring.flyway.url", postgresContainer::getJdbcUrl);
        registry.add("spring.flyway.user", postgresContainer::getUsername);
        registry.add("spring.flyway.password", postgresContainer::getPassword);

        // Kafka
        registry.add("spring.kafka.bootstrap-servers", kafkaContainer::getBootstrapServers);
        registry.add("spring.kafka.consumer.auto-offset-reset", () -> "earliest");

        // MinIO is not started in ITs: skip bucket auto-creation on startup
        registry.add("minio.auto-create-buckets", () -> "false");

        // Redis
        registry.add("spring.data.redis.host", redisContainer::getHost);
        registry.add("spring.data.redis.port", () -> redisContainer.getMappedPort(6379));

        // Disable S3 / Minio
        registry.add("minio.endpoint", () -> "http://localhost:9000");
        registry.add("minio.access-key", () -> "mock");
        registry.add("minio.secret-key", () -> "mock");

        // Use stub SMS and Email providers for tests
        registry.add("sms.provider", () -> "stub");
        registry.add("spring.mail.host", () -> "");
    }
}
