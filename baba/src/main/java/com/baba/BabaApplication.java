package com.baba;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

// Scheduling is enabled here (not only in the conditional backup
// module) so the idempotency-key cleanup always runs. The backup
// module's scheduled beans remain conditional on backups being enabled.
@EnableScheduling
@SpringBootApplication
public class BabaApplication {

    public static void main(String[] args) {
        SpringApplication.run(BabaApplication.class, args);
    }

}
