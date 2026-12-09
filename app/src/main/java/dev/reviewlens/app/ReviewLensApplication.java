package dev.reviewlens.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableCaching
public class ReviewLensApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReviewLensApplication.class, args);
    }
}
