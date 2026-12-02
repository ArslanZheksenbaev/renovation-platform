package kz.stroycheck;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * StroyCheck KZ - marketplace of construction brigades with milestone-based direct payments for
 * Kazakhstan.
 * JPA Auditing is configured in AuditingConfig with OffsetDateTime support.
 */
@SpringBootApplication
@EnableScheduling
public class StroycheckApplication {

    public static void main(String[] args) {
        SpringApplication.run(StroycheckApplication.class, args);
    }
}
