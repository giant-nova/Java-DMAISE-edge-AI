package com.industrial.safety.config;

import com.industrial.safety.security.JwtAuthenticationFilter;
import com.industrial.safety.security.FirebaseAppCheckFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security configuration for the Industrial Safety Ecosystem.
 *
 * <h3>Security Model</h3>
 * <ul>
 *   <li><b>Stateless JWT</b> – No HTTP session; every request carries a signed JWT.</li>
 *   <li><b>OAuth2 Resource Server</b> – Built-in JWT decoder validates the token signature
 *       against the configured JWKS URI (Keycloak / Auth0 / Firebase Auth).</li>
 *   <li><b>Firebase App Check</b> – Android device integrity is verified via a custom
 *       {@link FirebaseAppCheckFilter} that inspects the {@code X-Firebase-AppCheck} header.</li>
 *   <li><b>Method-level security</b> – {@code @PreAuthorize} guards are enabled for
 *       role-based access on sensitive service operations.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final FirebaseAppCheckFilter  firebaseAppCheckFilter;

    // -------------------------------------------------------------------------
    // Security Filter Chain
    // -------------------------------------------------------------------------

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // ── CSRF: disabled – stateless JWT API ───────────────────────────
            .csrf(AbstractHttpConfigurer::disable)

            // ── CORS ─────────────────────────────────────────────────────────
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))

            // ── Session management: stateless ────────────────────────────────
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            // ── Authorization rules ──────────────────────────────────────────
            .authorizeHttpRequests(auth -> auth
                // Public health & metrics endpoints
                .requestMatchers("/actuator/health", "/actuator/prometheus").permitAll()
                // Auth token endpoint (if we host our own token issuance)
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/**").permitAll()
                // WebSocket handshake (JWT validated at STOMP CONNECT layer)
                .requestMatchers("/ws-telemetry/**").permitAll()
                // Swagger / OpenAPI (dev only – restrict in prod profile)
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**").permitAll()
                // Everything else requires authentication
                .anyRequest().authenticated()
            )

            // ── OAuth2 Resource Server – JWT ──────────────────────────────────
            .oauth2ResourceServer(oauth2 ->
                oauth2.jwt(jwt -> {})  // decoder auto-configured from jwk-set-uri
            )

            // ── Custom filters ────────────────────────────────────────────────
            // Firebase App Check runs first to reject integrity-failed devices
            .addFilterBefore(firebaseAppCheckFilter,  UsernamePasswordAuthenticationFilter.class)
            // JWT filter populates SecurityContext before standard auth processing
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    // -------------------------------------------------------------------------
    // CORS Configuration
    // -------------------------------------------------------------------------

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(
            "http://localhost:3000",
            "https://safety-dashboard.example.com"
        ));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
            "Authorization", "Content-Type", "X-Firebase-AppCheck", "X-Request-ID"
        ));
        configuration.setExposedHeaders(List.of("X-Total-Count", "X-Trace-Id"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
