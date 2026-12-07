/**
 * Trách nhiệm file: Cấu hình thành phần hạ tầng Firebase Config cho ứng dụng Spring Boot.
 */

package com.splitdebt.api.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.FileInputStream;
import java.io.InputStream;

@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "app.firebase.enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
public class FirebaseConfig {

    @Value("${GOOGLE_APPLICATION_CREDENTIALS:}")
    private String credentialsPath;

    @PostConstruct
    void initializeFirebase() {
        if (!FirebaseApp.getApps().isEmpty()) {
            return;
        }

        try {
            GoogleCredentials credentials;
            if (credentialsPath != null && !credentialsPath.isBlank()) {
                try (InputStream stream = new FileInputStream(credentialsPath.trim())) {
                    credentials = GoogleCredentials.fromStream(stream);
                }
            } else {
                credentials = GoogleCredentials.getApplicationDefault();
            }
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(credentials)
                    .build();

            FirebaseApp.initializeApp(options);

            log.info(
                    "Firebase Admin initialized; FCM push is enabled"
            );

        } catch (Exception ex) {
            log.warn(
                    "Firebase credentials not found. " +
                            "Database notifications still work; " +
                            "FCM push is disabled: {}",
                    ex.getMessage()
            );
        }
    }
}
