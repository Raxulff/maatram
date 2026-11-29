package org.maatram;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class MaatramApplication {
    public static void main(String[] args) {
        SpringApplication.run(MaatramApplication.class, args);
    }
}
