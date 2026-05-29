package com.industrial.safety.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;

/**
 * Firebase Admin SDK bootstrap configuration.
 *
 * <p>Initializes the Firebase application exactly once at startup.
 * The service-account JSON path is read from {@code app.firebase.service-account-path}
 * (supports both {@code classpath:} and {@code file:} prefixes).
 *
 * <p>In Kubernetes / Cloud Run, supply the service account as a mounted Secret volume
 * and set {@code FIREBASE_SA_PATH=file:/run/secrets/firebase-sa.json}.
 */
@Slf4j
@Configuration
public class FirebaseConfig {

    @Value("${app.firebase.service-account-path}")
    private Resource serviceAccountResource;

    @Value("${app.firebase.project-id}")
    private String projectId;

    /**
     * Initializes {@link FirebaseApp} with credentials loaded from the service-account JSON.
     * Idempotent – skips initialization if the default app already exists
     * (safe across hot-reloads in dev mode).
     */
    @Bean
    public FirebaseApp firebaseApp() throws IOException {
        if (!FirebaseApp.getApps().isEmpty()) {
            log.info("Firebase app already initialized – reusing existing instance.");
            return FirebaseApp.getInstance();
        }

        try (InputStream serviceAccountStream = serviceAccountResource.getInputStream()) {
            GoogleCredentials credentials = GoogleCredentials.fromStream(serviceAccountStream);

            FirebaseOptions options = FirebaseOptions.builder()
                .setCredentials(credentials)
                .setProjectId(projectId)
                .build();

            FirebaseApp app = FirebaseApp.initializeApp(options);
            log.info("Firebase Admin SDK initialized for project: {}", projectId);
            return app;
        }
    }

    /**
     * Exposes the {@link FirebaseMessaging} singleton as a Spring-managed bean
     * for injection into services that dispatch FCM push notifications.
     */
    @Bean
    public FirebaseMessaging firebaseMessaging(FirebaseApp firebaseApp) {
        return FirebaseMessaging.getInstance(firebaseApp);
    }
}
